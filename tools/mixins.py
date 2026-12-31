"""Produce typed mixins from the exact server descriptors, including both command packet types."""
import json
from prepare import ROOT, version, namespace
from forge import render

LEGACY = json.loads((ROOT / 'tools/legacy-names.json').read_text())
HANDLER = 'ServerGamePacketListenerImpl'
PLAYER = 'ServerPlayer'
COMMON = 'ServerCommonPacketListenerImpl'


class Symbols:
    def __init__(self, base, mc, loader):
        v = version(mc)
        mode = namespace(mc, loader)
        key = mode if mode == 'inter' else mode + ('-12' if v < (1, 13) else '-13')
        names = LEGACY[key] if v < (1, 14, 4) else {}
        classes = {n: alias for alias, (n, members) in names.items()}
        self.data = {}
        for block in (base / 'symbols.txt').read_text(encoding='utf-8').split('\nC '):
            header, _, body = block.partition('\n')
            original, runtime = header.removeprefix('C ').split()
            name = classes.get(runtime) if names else original.rsplit('/', 1)[-1]
            if name not in (HANDLER, COMMON, PLAYER, 'Player', 'Component', 'Entity', 'TextComponent', 'Commands',
                            'ServerboundChatPacket', 'ServerboundChatCommandPacket', 'ServerboundChatCommandSignedPacket',
                            'PermissionSet', 'Permissions', 'CommandSourceStack'):
                continue
            aliases = {value: label for label, value in names[name][1].items()} if names else {}
            members = []
            for row in body.splitlines():
                kind, label, symbol, desc, access = row.split()
                members.append((kind, aliases.get(symbol, label), symbol, desc, int(access)))
            self.data[name] = (runtime, members)

    def cls(self, name):
        return self.data[name][0].replace('/', '.')

    def member(self, owner, label, kind='M', match=None, optional=False):
        for k, alias, symbol, desc, flags in self.data.get(owner, (None, []))[1]:
            if k == kind and alias == label and (match is None or match(desc)):
                return symbol, desc
        if not optional:
            raise ValueError(f'Missing {owner}.{label} in {self.data.get(owner, ("?",))[0]}')

    def method(self, owner, label):
        return self.member(owner, label)[0]

    def target(self, label, packet=None):
        desc = '(L' + self.data[packet][0] + ';)V' if packet else None
        member = self.member(HANDLER, label, match=lambda d: d == desc if desc else d.endswith(')V'))
        return ''.join(member)


def generate(base, mc, loader):
    v = version(mc)
    s = Symbols(base, mc, loader)
    component = s.cls('Component')
    string = s.cls('TextComponent') if v < (1, 19) else None
    literal = 'new '+string+'(text)' if string else component+'.'+s.method('Component','literal')+'(text)'
    send, desc = s.member(PLAYER, 'sendMessage' if v < (1,19) else 'sendSystemMessage',
                          match=lambda d: d in ('(L'+s.data['Component'][0]+';)V',
                                                '(L'+s.data['Component'][0]+';Ljava/util/UUID;)V'))
    if v < (1, 13):
        admin = 'qlogin$player().' + s.method('Entity','hasPermissions') + '(4,"loginmod")'
    elif v < (1, 21, 11):
        admin = 'qlogin$player().' + s.method('Player' if v >= (1,21,2) else 'Entity','hasPermissions') + '(4)'
    else:
        admin = ('qlogin$player().' + s.method(PLAYER, 'permissions') + '().' +
                 s.method('PermissionSet','hasPermission') + '(' + s.cls('Permissions') + '.' +
                 s.member('Permissions','COMMANDS_OWNER','F')[0] + ')')
    packets = []
    for method, packet in [('handleChatCommand', 'ServerboundChatCommandPacket'),
                           ('handleSignedChatCommand', 'ServerboundChatCommandSignedPacket')]:
        if method == 'handleChatCommand' and v < (1,19):
            continue
        if method == 'handleSignedChatCommand' and v < (1,20,5):
            continue
        packets.append(f'''@Inject(method="{s.target(method,packet)}", at=@At("HEAD"), cancellable=true, remap=false)
    private void qlogin{chr(36)}{method}({s.cls(packet)} packet, CallbackInfo ci) {{
        if (Gate.command(this,packet.{s.method(packet,'command')}(),qlogin$admin())) ci.cancel();
    }}''')
    guard = 'if (Gate.locked(this)) ci.cancel();'
    if v < (1, 19):
        guard = ('String raw = packet.' + s.method('ServerboundChatPacket', 'getMessage') + '();\n' +
                 '        if (raw.startsWith("/") ? Gate.command(this,raw.substring(1),qlogin$admin()) : Gate.locked(this)) ci.cancel();')
    restrict = ['handleMovePlayer','handleMoveVehicle','handlePlayerAction','handleUseItemOn','handleUseItem',
                'handleInteract','handleContainerClick','handleSetCreativeModeSlot']
    if s.member(HANDLER, 'handleCustomCommandSuggestions', optional=True):
        restrict.append('handleCustomCommandSuggestions')
    targets = ',\n        '.join('"' + s.target(method) + '"' for method in restrict)
    disconnect = s.member(COMMON if COMMON in s.data else HANDLER, 'disconnect',
                          match=lambda d: d == '(L'+s.data['Component'][0]+';)V')[0]
    files = {'Connection': render('Connection', {
        'HANDLER':s.cls(HANDLER), 'FIELD':s.member(HANDLER,'player','F')[0], 'PLAYER':s.cls(PLAYER),
        'ID':s.method('Entity','getUUID'), 'NAME':s.method('Entity','getScoreboardName'),
        'IP':s.method(PLAYER,'getIpAddress'), 'ADMIN':admin, 'SEND':send,
        'SENDER':', new UUID(0L,0L)' if 'java/util/UUID' in desc else '',
        'LITERAL':literal, 'DISCONNECT':disconnect,
        'TICK':s.target('tick'), 'LEAVE':s.target('onDisconnect'), 'PACKETS':'\n\n    '.join(packets),
        'CHAT':s.target('handleChat','ServerboundChatPacket'), 'CHAT_CLASS':s.cls('ServerboundChatPacket'),
        'CHAT_CHECK':guard,
        'INTERACTIONS':'@Inject(method={\n        '+targets+'\n    }, at=@At("HEAD"), cancellable=true, remap=false)',
    })}
    if v >= (1,13):
        field = s.member('Commands','dispatcher','F',optional=True)
        if field:
            dispatcher = field[0]
            inject = ('@Shadow(remap=false) @Final private CommandDispatcher<?> '+dispatcher+';\n\n'
                      '    @Inject(method="<init>", at=@At("RETURN"), remap=false)\n'
                      '    private void qlogin$init(CallbackInfo ci) {')
        else:
            dispatcher = 'dispatcher'
            name, desc = s.member('Commands','registerVanillaCommands')
            args = [c.lstrip('L').replace('/','.') for c in desc[1:-2].split(';') if c]
            inject = ('@Inject(method="'+name+desc+'", at=@At("RETURN"), remap=false)\n'
                      '    private static void qlogin$init(CommandDispatcher<?> dispatcher, '+args[1].replace('$','.')+
                      ' mode, '+args[2]+' context, CallbackInfo ci) {')
        if v < (1,21,11):
            privileged = 'source.' + s.method('CommandSourceStack','hasPermission') + '(4)'
        else:
            privileged = ('source.' + s.method('CommandSourceStack', 'permissions') + '().' +
                          s.method('PermissionSet','hasPermission') + '(' + s.cls('Permissions') + '.' +
                          s.member('Permissions','COMMANDS_OWNER','F')[0] + ')')
        files['CommandTree'] = render('CommandTree', {
            'COMMANDS':s.cls('Commands'), 'INJECT':inject, 'DISPATCHER':dispatcher,
            'SOURCE':s.cls('CommandSourceStack'), 'ENTITY':s.method('CommandSourceStack','getEntity'),
            'PRIVILEGED':privileged,
        })
    return files
