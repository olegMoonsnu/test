// Тело синхронного пользовательского действия списка после установки модуля nsdAnalyticsSource.
def columns = [
    // [code:'state', title:'Статус', type:'string']
]
def access = [
    row: { record -> true }, // Только если list сформирован NSD под правами текущего пользователя.
    field: { record, code -> false }, // Здесь нужна штатная проверка чтения атрибута.
    value: { record, code -> record[code] }
]

if (source != 'OBJECT_LIST' || list == null || subjects == null) {
    result.showMessage('Аналитика', 'Откройте разрешённое действие с панели списка объектов.')
    return
}
if (list.limitExceeded()) {
    result.showMessage('Аналитика', 'В списке больше 1000 объектов. Используйте постраничную аналитику.')
    return
}
try {
    String js = modules.nsdAnalyticsSource.openList(list, columns, 'Аналитика по текущей таблице', access)
    result.executeJavaScript(js)
} catch (Exception error) {
    result.showMessage('Аналитика', 'Не удалось подготовить отчёт. Проверьте модуль nsdAnalyticsSource и проекцию колонок. (' +
        error.getClass().getSimpleName() + ')')
}
