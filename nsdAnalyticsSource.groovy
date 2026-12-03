import groovy.json.JsonOutput
import java.nio.charset.StandardCharsets

/** Receives a bounded projection supplied by the host under the current user's ACL. */
class AnalyticsPayload {
    static final int MAX_ROWS = 100000
    static final int MAX_BYTES = 16 * 1024 * 1024
    static final int MAX_PAGE_ROWS = 2000
    static final int MAX_PAGE_BYTES = 4 * 1024 * 1024
    static final int MAX_EVENT_ROWS = 1000
    static final int MAX_EVENT_BYTES = 1024 * 1024

    private static final List TYPES = ['string', 'number', 'boolean', 'date', 'array', 'object', 'reference', 'mixed'].asImmutable()

    static String encode(Iterable records, Collection<String> requestedFields,
                         Closure<Boolean> mayReadRow, Closure<Boolean> mayReadField,
                         Closure readProjectedField) {
        if (records == null || requestedFields == null) throw new IllegalArgumentException('Missing input')
        List<String> names = requestedFields.toList().unique()
        if (names.size() > 96 || !names.every { validKey(it) }) throw new IllegalArgumentException('Invalid field list')
        encodeRows(records, names, mayReadRow, mayReadField, readProjectedField, '[', ']', MAX_ROWS, MAX_BYTES, false)
    }

    /** The host supplies the same authorized list schema for each page, with total set on the first page. */
    static String encodeTablePage(Iterable records, Collection<Map> visibleColumns, Integer total, String nextCursor,
                                  Closure<Boolean> mayReadRow, Closure<Boolean> mayReadField,
                                  Closure readProjectedField) {
        if (records == null || !visibleColumns) {
            throw new IllegalArgumentException('Invalid list page or column count')
        }
        if (total != null && (total < 0 || total > MAX_ROWS)) throw new IllegalArgumentException('Invalid list total')
        if (nextCursor != null && (!nextCursor || nextCursor.length() > 2048)) {
            throw new IllegalArgumentException('Invalid list cursor')
        }
        List<Map> columns = normalizeColumns(visibleColumns)
        List<String> names = columns.collect { it.code }
        if (!names.contains('uuid')) names.add('uuid')
        String prefix = total == null ? '{"rows":[' :
            '{"version":1,"total":' + total + ',"columns":' + JsonOutput.toJson(columns) + ',"rows":['
        String suffix = '],"nextCursor":' + JsonOutput.toJson(nextCursor) + '}'
        encodeRows(records, names, mayReadRow, mayReadField, readProjectedField, prefix, suffix,
            MAX_PAGE_ROWS, MAX_PAGE_BYTES, true)
    }

    static String encodeEvent(Iterable records, Collection<Map> visibleColumns, String title,
                              Closure<Boolean> mayReadRow, Closure<Boolean> mayReadField,
                              Closure readProjectedField) {
        List<Map> columns = normalizeColumns(visibleColumns)
        Map options = [title:columnText(title, 'Аналитика по текущей таблице'), columns:columns]
        String suffix = '],"config":' + JsonOutput.toJson(options) + '}'
        encodeRows(records, columns.collect { it.code }, mayReadRow, mayReadField, readProjectedField,
            '{"rows":[', suffix, MAX_EVENT_ROWS, MAX_EVENT_BYTES, false)
    }

    private static List<Map> normalizeColumns(Collection<Map> visibleColumns) {
        if (visibleColumns == null || visibleColumns.size() > 96) {
            throw new IllegalArgumentException('Invalid list column count')
        }
        List<Map> columns = visibleColumns.collect { column ->
            if (!(column instanceof Map) || !validKey(column.code) || !(column.type in TYPES)) {
                throw new IllegalArgumentException('Invalid list column')
            }
            [code: column.code, title: columnText(column.title, column.code), type: column.type,
             unit: columnText(column.unit, '')]
        }
        List<String> names = columns.collect { it.code }
        if (names.toSet().size() != names.size()) throw new IllegalArgumentException('Duplicate list column')
        columns
    }

    private static String columnText(Object value, String fallback) {
        if (value == null) return fallback
        if (!(value instanceof CharSequence) || value.length() > 180) throw new IllegalArgumentException('Invalid column label')
        value.toString()
    }

    private static String encodeRows(Iterable records, List<String> names, Closure<Boolean> mayReadRow,
                                     Closure<Boolean> mayReadField, Closure readProjectedField,
                                     String prefix, String suffix, int maxRows, int maxBytes, boolean table) {
        StringBuilder out = new StringBuilder(prefix)
        int count = 0, visited = 0
        int bytes = prefix.getBytes(StandardCharsets.UTF_8).length + suffix.getBytes(StandardCharsets.UTF_8).length
        if (bytes > maxBytes) throw new IllegalArgumentException('Payload byte limit exceeded')
        for (record in records) {
            if (++visited > maxRows) throw new IllegalArgumentException('Source row limit exceeded')
            if (mayReadRow.call(record) != true) continue
            Map dto = [:]
            for (String field in names) {
                if (mayReadField.call(record, field) == true) {
                    dto[field] = clean(readProjectedField.call(record, field), 0, [nodes: 0])
                }
            }
            if (table && (!(dto.uuid instanceof String) || !dto.uuid.trim())) {
                throw new IllegalArgumentException('List row has no authorized UUID')
            }
            String entry = JsonOutput.toJson(dto)
            bytes += entry.getBytes(StandardCharsets.UTF_8).length + (count ? 1 : 0)
            if (bytes > maxBytes) throw new IllegalArgumentException('Payload byte limit exceeded')
            if (count++) out.append(',')
            out.append(entry)
        }
        out.append(suffix).toString()
    }

    private static boolean validKey(Object k) {
        k instanceof String && k.size() > 0 && k.size() <= 128 &&
            k.split('\\.', -1).every { it && !(it in ['__proto__','constructor','prototype']) } &&
            !(k =~ /[\x00-\x1f]/).find()
    }

    private static Object clean(Object v, int depth, Map budget) {
        if (++budget.nodes > 1024 || depth > 8) throw new IllegalArgumentException('Attribute too complex')
        if (v == null || v instanceof Boolean) return v
        if (v instanceof String && v.size() <= 16384) return v
        if (v instanceof Number) return Double.isFinite(v.doubleValue()) ? v : null
        if (v instanceof Date) return v.time
        if (v instanceof UUID) return v.toString()
        if ((v.getClass() == ArrayList || v.getClass() == LinkedList) && v.size() <= 128) {
            return v.collect { clean(it, depth + 1, budget) }
        }
        if ((v.getClass() == LinkedHashMap || v.getClass() == HashMap) && v.size() <= 96) {
            Map result = [:]
            v.each { key, value ->
                if (!validKey(key)) throw new IllegalArgumentException('Invalid nested key')
                result[key] = clean(value, depth + 1, budget)
            }
            return result
        }
        throw new IllegalArgumentException('Supply a projected scalar, Map or List')
    }
}

// Методы модуля nsdAnalyticsSource. Устанавливайте собранный dist/nsdAnalyticsSource.groovy.

String openList(Iterable list, Collection<Map> columns, String title, Map access) {
    requireAccess(access)
    if (list == null) throw new IllegalArgumentException('Откройте аналитику с панели списка.')
    if (list.limitExceeded()) {
        throw new IllegalArgumentException('В списке больше 1000 объектов. Используйте постраничную аналитику.')
    }
    String json = AnalyticsPayload.encodeEvent(list, columns, title, access.row, access.field, access.value)
    String data = json.getBytes('UTF-8').encodeBase64().toString()
    return """
(async function () {
    if (typeof window.NSDAnalytics?.open !== 'function') {
        window.alert('Загрузите NSD Analytics Studio в текущем окне.');
        return;
    }
    try {
        const bytes = Uint8Array.from(atob('${data}'), char => char.charCodeAt(0));
        const packet = JSON.parse(new TextDecoder('utf-8', {fatal:true}).decode(bytes));
        await window.NSDAnalytics.open(packet.rows, packet.config);
    } catch (error) {
        window.alert('Не удалось открыть Studio. Проверьте конфигурацию отчёта.');
    }
})();
""".toString()
}

String openPaged(String scope, String title) {
    if (!scope?.trim() || scope.length() > 2048 || title == null || title.length() > 180) {
        throw new IllegalArgumentException('Не задан контекст аналитики списка.')
    }
    String args = JsonOutput.toJson([scope, title]).replace('<', '\\u003c')
    return """
(async function () {
    if (typeof window.openNsdAnalyticsList !== 'function') {
        window.alert('Подключите источник страниц аналитики в текущем окне.');
        return;
    }
    try {
        await window.openNsdAnalyticsList(...${args});
    } catch (error) {
        if (typeof window.NSDAnalytics?.openTable !== 'function') {
            window.alert('Загрузите версию Studio с поддержкой постраничных отчётов.');
        }
    }
})();
""".toString()
}

String page(String cursor, Closure readPage, Map access) {
    requireAccess(access)
    if (cursor != null && (!cursor.trim() || cursor.length() > 2048)) {
        throw new IllegalArgumentException('Некорректный курсор аналитики.')
    }
    def batch = readPage(cursor)
    if (!(batch instanceof Map) || !(batch.rows instanceof Iterable) ||
        !(batch.columns instanceof Collection) || !batch.containsKey('nextCursor') ||
        (batch.nextCursor != null && (!(batch.nextCursor instanceof String) || batch.nextCursor == cursor))) {
        throw new IllegalArgumentException('Источник вернул некорректную страницу аналитики.')
    }
    Integer total = null
    if (cursor == null) {
        if (!(batch.total instanceof Integer || batch.total instanceof Long) ||
            batch.total < 0 || batch.total > AnalyticsPayload.MAX_ROWS) {
            throw new IllegalArgumentException('Для первой страницы нужен точный итог до 100 000 объектов.')
        }
        total = batch.total.intValue()
    }
    AnalyticsPayload.encodeTablePage(batch.rows, batch.columns, total, batch.nextCursor, access.row, access.field, access.value)
}

private void requireAccess(Map access) {
    if (!(access?.row instanceof Closure) || !(access?.field instanceof Closure) ||
        !(access?.value instanceof Closure)) {
        throw new IllegalArgumentException('Настройте проверки доступа к строкам и полям отчёта.')
    }
}
