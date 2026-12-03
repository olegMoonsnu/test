// Standalone example. Inside NSD, bind the scope, page query and ACL to the current user.
String cursor = args ? args[0] : null
if (cursor != null && !(cursor in ['1000', '2000'])) {
    throw new IllegalArgumentException('Unknown cursor for the synthetic list')
}

int total = 2501
int from = cursor == null ? 0 : cursor.toInteger()
int to = Math.min(from + 1000, total)
def columns = [
    [code:'status', title:'Статус', type:'string'],
    [code:'dueAt', title:'Срок', type:'date'],
    [code:'minutes', title:'Время решения', type:'number', unit:'мин']
]
def records = (from..<to).collect { index ->
    [uuid:'demo$' + (index + 1), status:index == total - 1 ? 'Проверить' : 'Закрыта',
     dueAt:null, minutes:index + 1]
}
String nextCursor = to < total ? to.toString() : null
String payload = AnalyticsPayload.encodeTablePage(records, columns, cursor == null ? total : null, nextCursor,
    { row -> row.uuid.startsWith('demo$') },
    { row, code -> code in ['uuid', 'status', 'dueAt', 'minutes'] },
    { row, code -> row[code] })

println payload
