import groovy.json.JsonSlurper

class TableRows extends ArrayList {
    boolean truncated = false
    boolean limitExceeded() { truncated }
}

class ActionResult {
    List messages = []
    List scripts = []
    void showMessage(String title, String value) { messages << value }
    void executeJavaScript(String value) { scripts << value }
}

def module = new GroovyShell().parse(new File('dist/nsdAnalyticsSource.groovy'))
def json = new JsonSlurper()
def columns = [[code:'state', title:'Статус', type:'string'],
               [code:'dueAt', title:'Срок', type:'date']]
def access = [
    row: { r -> r.uuid != 'hidden' },
    field: { r, c -> c != 'dueAt' || r.uuid != 'a' },
    value: { r, c -> r[c] }
]
def list = new TableRows()
list.addAll([[uuid:'a', state:'В работе', dueAt:'PRIVATE_FIELD'],
             [uuid:'hidden', state:'PRIVATE_ROW'],
             [uuid:'b', state:'Закрыта', dueAt:null]])
String js = module.openList(list, columns, 'Список заявок', access)
def encoded = js =~ /atob\('([A-Za-z0-9+\/=]+)'\)/
assert encoded.find()
def snapshot = json.parseText(new String(encoded.group(1).decodeBase64(), 'UTF-8'))
assert snapshot.config.columns*.code == ['state', 'dueAt']
assert snapshot.rows == [[state:'В работе'], [state:'Закрыта', dueAt:null]]

def action = new File('groovy/integration/OpenAnalyticsFromList.groovy')
def result = new ActionResult()
new GroovyShell(new Binding([
    list:list, source:'OBJECT_LIST', subjects:[], result:result, modules:[nsdAnalyticsSource:module]
])).evaluate(action)
assert result.messages.empty && result.scripts.size() == 1

Closure source = { cursor ->
    assert cursor in [null, '1000', '2000']
    int from = cursor == null ? 0 : cursor.toInteger()
    int to = Math.min(from + 1000, 2501)
    def rows = (from..<to).collect { i ->
        [uuid:'demo$' + i, state:i == 2500 ? 'Последняя заявка' : 'Закрыта', dueAt:null]
    }
    [total:2501L, rows:rows, columns:columns, nextCursor:to == 2501 ? null : to.toString()]
}
String first = module.page(null, source, access)
String second = module.page('1000', source, access)
String third = module.page('2000', source, access)
assert json.parseText(first).total == 2501
assert json.parseText(first).columns*.code == ['state', 'dueAt']
assert json.parseText(second).keySet() == ['rows', 'nextCursor'] as Set
assert json.parseText(third).rows.last().state == 'Последняя заявка'
assert json.parseText(third).nextCursor == null

String launcher = module.openPaged('report$1', 'Модуль аналитики')
assert launcher.contains('window.openNsdAnalyticsList')
assert !launcher.contains('Последняя заявка')
assert !module.openPaged('report$1', 'Заголовок </script>').contains('</script>')
def rejected = { op ->
    boolean refused = false
    try { op() } catch (IllegalArgumentException expected) { refused = true }
    assert refused
}
list.truncated = true
rejected { module.openList(list, columns, 'Список', access) }
rejected { module.page(null, source, [:]) }
rejected { module.page('', source, access) }
rejected { module.page(null, { [rows:[], columns:columns, nextCursor:null] }, access) }
rejected { module.page('repeat', { [rows:[], columns:columns, nextCursor:'repeat'] }, access) }

if (args.length) {
    def dir = new File(args[0])
    ['first.json':first, '1000.json':second, '2000.json':third,
     'launcher.js':launcher, 'event.js':js].each { filename, contents ->
        new File(dir, filename).setText(contents, 'UTF-8')
    }
}
println 'Naumen module: deployable script, short event, ACL projection, 2501 objects across three pages and scope launch passed.'
