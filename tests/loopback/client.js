// Only emit fixed observations to the parent. Never echo a chat message or command argument.
const mineflayer = require('mineflayer')
const input = require('node:readline').createInterface({input: process.stdin})
let bot, riding
function connect (username) {
  if (!/^QTest[0-9a-f]{6}$/.test(username)) throw Error('Invalid fixture name')
  bot = mineflayer.createBot({
    host: '127.0.0.1', port: Number(process.argv[2]), username,
    auth: 'offline', version: process.argv[3], hideErrors: true
  })
  riding = null
  bot._client.on('set_passengers', ({entityId, passengers}) => {
    if (bot.entity && passengers.includes(bot.entity.id)) riding = entityId
    else if (riding === entityId) riding = null
  })
  bot.on('entityGone', e => { if (e.id === riding) riding = null })
  bot.once('spawn', () => console.log('SPAWNED'))
  bot.on('kicked', reason => {
    const summary = String(JSON.stringify(reason)).toLowerCase()
    const labels = ['outdated', 'version', 'unsupported', 'protocol', 'translation', 'internal', 'exception',
      'packet', 'decoder', 'registry', 'encoder', 'unexpected', 'configuration', 'disconnect', 'server',
      'connect', 'read timeout', 'invalid', 'forge', 'chat', 'profile', 'auth', 'lobby', 'transfer',
      'duplicate', 'unknown', 'required', 'whitelist', 'incompatible', 'too many', 'resource',
      'illegal', 'malformed', 'flood', 'timeout', 'payload', 'rate', 'encode', 'decode', 'login', 'throttle',
      'handle', 'corrupt', 'unrecognized', 'send', 'failed', 'network', 'size', 'large',
      'player', 'plugin', 'channel', 'read', 'sequence', 'missing', 'brand', 'handshake']
    console.log('KICKED ' + labels.filter(s => summary.includes(s)).join(' '))
  })
  bot.on('end', () => console.log('ENDED'))
  bot.on('error', () => console.log('ERROR'))
  bot.on('messagestr', (m, position, component) => {
    if (position === 'game_info') return
    if (component && /^commands[.]list[.]/.test(component.translate || '')) return console.log('LIST')
    if (component && component.translate === 'commands.generic.permission') return console.log('HOST_DENIED')
    const results = [
      [/Email linked/i, 'ACCOUNT'],
      [/Log in before using other commands/i, 'BLOCKED'],
      [/There are .* players|players online|online players|players[.]list|commands[.]list/i, 'LIST'],
      [/Enter \/login .*authenticator/i, 'FACTOR'],
      [/login successful|registration successful/i, 'AUTH'],
      [/logged out/i, 'LOGOUT'],
      [/QLogin doctor/i, 'DOCTOR'],
      [/do not have permission/i, 'HOST_DENIED'],
      [/permission denied/i, 'DENIED'],
      [/password changed successfully/i, 'CHANGED'],
      [/console only.*without a password/i, 'CONSOLE'],
      [/\/account status .*password.*logout/i, 'MENU']
    ]
    for (const [pattern, tag] of results) {
      if (pattern.test(m)) return console.log(tag)
    }
  })
}
function mount (kind) {
  const start = Date.now()
  function acquire () {
    const target = bot.nearestEntity(e => e.name && e.name.toLowerCase().includes(kind) &&
      e.position.distanceTo(bot.entity.position) < 5)
    if (!target) {
      if (Date.now() - start < 4500) return setTimeout(acquire, 80)
      return console.log('MISSING')
    }
    bot.mount(target)
    const sent = Date.now()
    function observe () {
      if (riding !== null) return console.log('ON')
      if (Date.now() - sent >= 1200) return console.log('OFF')
      setTimeout(observe, 45)
    }
    observe()
  }
  acquire()
}
async function completions (root) {
  const allowed = root === 'account'
    ? ['status', 'password', 'totp', 'logout']
    : ['status', 'doctor', 'reload', 'info', 'lock', 'unregister']
  try {
    const list = await bot.tabComplete('/' + root + ' ', false, false, 8500)
    const labels = list.map(item => typeof item === 'string' ? item : item.match)
    if (labels.some(label => !allowed.includes(label))) return console.log('EXTRA')
    if (allowed.some(label => !labels.includes(label))) return console.log('INCOMPLETE')
    console.log('LITERALS')
  } catch {
    console.log('NO_COMPLETIONS')
  }
}

input.on('line', line => {
  if (line.startsWith('connect ')) connect(line.slice(8))
  else if (line === 'tab account' || line === 'tab qlogin') completions(line.slice(4))
  else if (line.startsWith('mount ')) mount(line.slice(6))
  else if (line === 'riding') console.log(riding === null ? 'OFF' : 'ON')
  else if (line === 'exitRide') { if (riding !== null && bot.vehicle) bot.dismount() }
  else if (line === 'disconnect') bot.quit()
  else if (line === 'quit') process.exit(0)
  else if (line.startsWith('/')) bot.chat(line)
})
