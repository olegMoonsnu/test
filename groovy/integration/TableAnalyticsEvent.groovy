import groovy.json.JsonOutput

// Тело синхронного пользовательского действия списка.
// 'message' — штатный отчёт, 'checkClient' — проверка JS, 'studio' — интерактивная панель.
String mode = 'message'
def columns = [
    // [code:'state', title:'Статус', type:'string'],
    // [code:'minutes', title:'Время решения', type:'number', unit:'мин']
]

// Проверка строки опирается на list, сформированный NSD для текущего пользователя.
// Если ваше действие получает более широкий список, задайте штатную проверку права на строку.
def mayReadRow = { record -> true }
// Разрешайте поля здесь только после проверки чтения. Для неодинаковых прав проверяйте каждый объект.
def mayReadField = { record, code -> false }
def readProjectedField = { record, code -> record[code] }

String title = 'Аналитика по текущей таблице'
String stage = 'контекст действия'
String tooMany = 'Список действия превышает лимит 1000 объектов. Сузьте фильтр или используйте постраничную аналитику.'
try {
    if (source != 'OBJECT_LIST' || list == null) {
        result.showMessage(title, 'Привяжите действие к кнопке «к объектам списка».')
        return
    }
    if (subjects == null) {
        result.showMessage(title, 'Действие недоступно текущему пользователю.')
        return
    }
    if (mode == 'checkClient') {
        stage = 'передача JavaScript'
        result.executeJavaScript('window.alert(typeof window.NSDAnalytics?.open === "function" ? "JavaScript дошёл. Ресурс NSD Analytics Studio найден." : "JavaScript дошёл. Загрузите NSD Analytics Studio в этом окне.");')
        return
    }
    if (list.limitExceeded()) {
        result.showMessage(title, tooMany)
        return
    }

    stage = 'настройки колонок'
    if (!(mode in ['message', 'studio']) || columns.size() > 96 ||
        columns.collect { it.code }.toSet().size() != columns.size()) {
        throw new IllegalArgumentException('Invalid report configuration')
    }
    def schema = columns.collect { column ->
        String code = column.code
        if (!(code ==~ /[\p{L}\p{N}_$-]{1,128}/) || code in ['constructor', 'prototype', '__proto__'] ||
            !(column.type in ['string', 'number', 'boolean', 'date']) ||
            !(column.title instanceof String) || column.title.size() > 180 ||
            (column.unit != null && (!(column.unit instanceof String) || column.unit.size() > 180))) {
            throw new IllegalArgumentException('Invalid report column')
        }
        [code:code, title:column.title, type:column.type, unit:column.unit ?: '']
    }

    stage = 'чтение разрешённых строк и полей'
    def rows = []
    int visited = 0, bytes = 0
    for (record in list) {
        if (++visited > 1000) {
            result.showMessage(title, tooMany)
            return
        }
        if (mayReadRow(record) != true) continue
        def row = [:]
        for (column in schema) {
            String code = column.code
            if (mayReadField(record, code) != true) continue
            def value = readProjectedField(record, code)
            if (value != null) {
                switch (column.type) {
                    case 'string':
                        if (!(value instanceof CharSequence) || value.length() > 16384) {
                            throw new IllegalArgumentException('Expected a bounded text value')
                        }
                        value = value.toString()
                        break
                    case 'boolean':
                        if (!(value instanceof Boolean)) throw new IllegalArgumentException('Expected a boolean')
                        break
                    case 'date':
                        if (value instanceof Date) value = value.time
                        if (!(value instanceof Number) || !Double.isFinite(value.doubleValue()) ||
                            Math.abs(value.doubleValue()) > 8640000000000000) {
                            throw new IllegalArgumentException('Expected a date or epoch milliseconds')
                        }
                        break
                    case 'number':
                        if (!(value instanceof Number) || !Double.isFinite(value.doubleValue())) {
                            throw new IllegalArgumentException('Expected a finite number')
                        }
                        break
                }
            }
            row[code] = value
        }
        bytes += JsonOutput.toJson(row).getBytes('UTF-8').length + 1
        if (bytes > 1024 * 1024) {
            result.showMessage(title, 'Отчёт слишком велик для события. Сузьте фильтр или уменьшите число колонок.')
            return
        }
        rows << row
    }

    if (mode == 'studio') {
        stage = 'передача JavaScript'
        String json = JsonOutput.toJson([rows:rows, config:[title:title, columns:schema]])
        if (json.getBytes('UTF-8').length > 1024 * 1024) {
            result.showMessage(title, 'Отчёт слишком велик для события. Сузьте фильтр или уменьшите число колонок.')
            return
        }
        String data = json.getBytes('UTF-8').encodeBase64().toString()
        String js = """
(async function () {
    try {
        const studio = window.NSDAnalytics;
        if (!studio || typeof studio.open !== 'function') {
            window.alert('Событие сработало. Загрузите NSD Analytics Studio в этом окне или включите режим message.');
            return;
        }
        const bytes = Uint8Array.from(atob('${data}'), char => char.charCodeAt(0));
        const packet = JSON.parse(new TextDecoder('utf-8', {fatal:true}).decode(bytes));
        await studio.open(packet.rows, packet.config);
    } catch (error) {
        window.alert('Не удалось открыть Studio. Проверьте клиентский ресурс и политику браузера на стенде.');
    }
})();
""".toString()
        result.executeJavaScript(js)
        return
    }

    stage = 'расчёт штатного отчёта'
    def escapeHtml = { value -> value.toString().replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;') }
    def lines = ["<b>Объектов по текущему фильтру: ${rows.size()}</b>"]
    for (column in schema) {
        def permitted = rows.findAll { it.containsKey(column.code) }
        if (!permitted) continue
        def values = permitted.collect { it[column.code] }.findAll { it != null && it != '' }
        lines << "<b>${escapeHtml(column.title)}</b> · заполнено: ${values.size()} из ${permitted.size()}"
        if (!values) continue
        if (column.type == 'number') {
            BigDecimal sum = values.sum { new BigDecimal(it.toString()) }
            def mean = sum.divide(BigDecimal.valueOf(values.size()), 2, java.math.RoundingMode.HALF_UP)
            lines << "Среднее: ${mean.stripTrailingZeros().toPlainString()} ${escapeHtml(column.unit)}"
            continue
        }
        def counts = values.countBy { value ->
            if (column.type == 'boolean') return value ? 'Да' : 'Нет'
            if (column.type == 'date') return new Date(value.longValue()).format('yyyy-MM', TimeZone.getTimeZone('UTC'))
            value
        }.entrySet().toList().sort { a, b -> (b.value <=> a.value) ?: (a.key <=> b.key) }
        def shown = counts.take(8)
        shown.each { entry -> lines << "${escapeHtml(entry.key.take(120))} — ${entry.value}" }
        if (counts.size() > shown.size()) lines << "Остальные — ${values.size() - shown.sum { it.value }}"
    }
    result.showMessage(title, lines.join('<br>'))
} catch (Exception error) {
    result.showMessage(title, 'Ошибка на этапе «' + stage + '» (' + error.getClass().getSimpleName() + ').')
}
