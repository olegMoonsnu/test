import groovy.json.JsonSlurper

class EventRows extends ArrayList {
    boolean truncated = false
    boolean limitExceeded() { truncated }
}

class EventResult {
    List messages = []
    List scripts = []
    void showMessage(String title, String text) { messages << text }
    void executeJavaScript(String value) { scripts << value }
}

def original = new File('groovy/integration/TableAnalyticsEvent.groovy').getText('UTF-8')
def run = { body, rows, type = 'OBJECT_LIST', selected = [] ->
    def result = new EventResult()
    def vars = new Binding([source:type, list:rows, subjects:selected, result:result])
    new GroovyShell(vars).evaluate(body)
    result
}
def rows = new EventRows()
rows.addAll([
    [visible:true, state:'<В работе & проверка>', minutes:0],
    [visible:true, state:'Закрыта', minutes:90, restricted:true],
    [visible:false, state:'PRIVATE_ROW', minutes:999]
])
assert run(original, rows, 'OBJECT_LIST', [rows.first()]).messages.first().endsWith('3</b>')
assert run(original, rows, 'OBJECT_CARD').messages.first().contains('к объектам списка')
assert run(original, rows, 'OBJECT_LIST', null).messages.first().contains('недоступно')
assert run(original, new EventRows()).messages.first().endsWith('0</b>')

def body = original.replace('// [code:', '[code:')
    .replace('{ record -> true }', '{ record -> record.visible == true }')
    .replace('{ record, code -> false }', "{ record, code -> code == 'state' || !record.restricted }")
def report = run(body, rows)
assert report.scripts.empty
assert report.messages.first().contains('Объектов по текущему фильтру: 2')
assert report.messages.first().contains('&lt;В работе &amp; проверка&gt; — 1')
assert !report.messages.first().contains('PRIVATE_ROW')
assert report.messages.first().contains('Среднее: 0 мин')

def probe = run(original.replace("'message'", "'checkClient'"), rows)
assert probe.messages.empty
assert probe.scripts.first().contains('JavaScript дошёл')

def studioBody = body.replace("String mode = 'message'", "String mode = 'studio'")
def studio = run(studioBody, rows)
assert studio.messages.empty && studio.scripts.size() == 1
def packet = studio.scripts.first() =~ /atob\('([A-Za-z0-9+\/=]+)'\)/
assert packet.find()
def payload = new JsonSlurper().parseText(new String(packet.group(1).decodeBase64(), 'UTF-8'))
assert payload.config.columns*.code == ['state', 'minutes']
assert payload.rows == [[state:'<В работе & проверка>', minutes:0], [state:'Закрыта']]

def boundary = new EventRows()
1000.times { boundary << [:] }
assert run(original, boundary).messages.first().endsWith('1000</b>')
boundary << [:]
assert run(original, boundary).messages.first().contains('превышает лимит 1000')
rows.truncated = true
def refused = run(studioBody, rows)
assert refused.scripts.empty && refused.messages.first().contains('превышает лимит 1000')

if (args.length) new File(args[0]).setText(studio.scripts.first(), 'UTF-8')
println 'NSD synchronous event: native summary, JS check, projected payload, empty and truncated lists passed.'
