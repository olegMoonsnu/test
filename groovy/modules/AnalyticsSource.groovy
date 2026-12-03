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
