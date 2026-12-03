import groovy.json.JsonSlurper

int reads = 0
def secret = new Object()
def source = [[id:'A', n:2, forbidden:secret], [id:'B', n:3, forbidden:secret]]
def json = AnalyticsPayload.encode(source, ['id','n','forbidden'],
    { o -> o.id == 'A' }, { o, code -> code != 'forbidden' },
    { o, code -> reads++; o[code] })
assert reads == 2
assert new JsonSlurper().parseText(json) == [[id:'A',n:2]]
def encode = { value ->
    AnalyticsPayload.encode([[v:value]], ['v'], { true }, { r, c -> true }, { r,c -> r[c] })
}
assert new JsonSlurper().parseText(encode([label:'<пример>', values:[false,null,-3], date:new Date(0)]))[0].v.date == 0
assert new JsonSlurper().parseText(encode(Double.NaN))[0].v == null
for (v in [secret, ['constructor':'reserved'], 'x'*16385, new HashSet([1])]) {
    boolean refused = false
    try { encode(v) } catch (IllegalArgumentException expected) { refused = true }
    assert refused
}
assert AnalyticsPayload.encode([], ['n'], {true}, {r,c->true}, {r,c->r[c]}) == '[]'
println 'Groovy DTO projection, row/field authorization, JSON types and rejection limits passed.'

def columns = [
    [code:'status', title:'Статус', type:'string'],
    [code:'dueAt', title:'Срок', type:'date'],
    [code:'tags', title:'Метки', type:'array'],
    [code:'note', title:'Примечание', type:'string']
]
def batch = [
    [uuid:'demo$1', status:'В работе', dueAt:new Date(1000), tags:['важно'], note:'HIDDEN_FIELD'],
    [uuid:'HIDDEN_ROW', status:'Закрыта']
]
def first = AnalyticsPayload.encodeTablePage(batch, columns, 2, 'next-page',
    { r -> r.uuid != 'HIDDEN_ROW' }, { r, c -> c != 'note' }, { r, c -> r[c] })
assert !first.contains('HIDDEN_')
def parsed = new JsonSlurper().parseText(first)
assert parsed.version == 1
assert parsed.total == 2
assert parsed.columns*.code == ['status', 'dueAt', 'tags', 'note']
assert parsed.rows == [[uuid:'demo$1', status:'В работе', dueAt:1000, tags:['важно']]]
assert parsed.nextCursor == 'next-page'
def last = AnalyticsPayload.encodeTablePage([[uuid:'demo$2', status:'Закрыта']], columns, null, null,
    { true }, { r,c -> c != 'note' }, { r,c -> r[c] })
assert new JsonSlurper().parseText(last) == [rows:[[uuid:'demo$2', status:'Закрыта', dueAt:null, tags:null]], nextCursor:null]

def wideColumns = (1..96).collect { [code:('column' + it), type:'number'] }
def wide = AnalyticsPayload.encodeTablePage([[uuid:'demo$1']], wideColumns, 1, null,
    { true }, { r,c -> true }, { r,c -> r[c] })
assert new JsonSlurper().parseText(wide).rows[0].size() == 97

def rejectPage = { action ->
    boolean refused = false
    try { action() } catch (IllegalArgumentException expected) { refused = true }
    assert refused
}
rejectPage {
    AnalyticsPayload.encodeTablePage(batch, columns, 2, null, { true }, { r,c -> c != 'uuid' }, { r,c -> r[c] })
}
rejectPage {
    AnalyticsPayload.encodeTablePage([], [columns[0], columns[0]], 0, null,
        { true }, { r,c -> true }, { r,c -> r[c] })
}
rejectPage {
    AnalyticsPayload.encodeTablePage([[:]] * 2001, columns, 0, null,
        { false }, { r,c -> false }, { r,c -> r[c] })
}
rejectPage {
    def large = ('я' * 16000)
    def largeRows = (1..100).collect { [uuid:('large' + it), note:large] }
    AnalyticsPayload.encodeTablePage(largeRows, columns, 100, null,
        { true }, { r,c -> true }, { r,c -> r[c] })
}
println 'Table page schema, row and field authorization, cursor, and limits passed.'
