"""Forge versions predating bundled Mixin use native command and player events."""
from prepare import ROOT, version

TEMPLATES = ROOT / 'src/templates'


def render(template, replacements):
    text = (TEMPLATES / (template + '.java.in')).read_text(encoding='utf-8')
    for key, value in replacements.items():
        text = text.replace('@' + key + '@', value)
    return text


def generate(mc, release):
    v = version(mc)
    classic = v < (1, 13)
    game_event = v < (1, 14, 4)
    eight = v < (1, 9)
    player = 'EntityPlayerMP' if v < (1, 14) else 'ServerPlayerEntity'
    text = 'ChatComponentText' if eight else 'TextComponentString' if v < (1,14) else 'StringTextComponent'
    imports = ''
    bus = 'MinecraftForge.EVENT_BUS.register(this);'
    fields = ('field_70165_t','field_70163_u','field_70161_v') if v < (1,15) else ('func_226277_ct_()','func_226278_cu_()','func_226281_cx_()')
    if classic:
        imports = '''import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;'''
        if v < (1,8,9):
            bus += ' net.minecraftforge.fml.common.FMLCommonHandler.instance().bus().register(this);'
        init = '@Mod.EventHandler public void init(FMLPreInitializationEvent event) { ' + bus + ' }'
        annotation = '@Mod(modid="qlogin", name="QLogin", version="' + release + '", serverSideOnly=true, acceptableRemoteVersions="*")'
        commands = render('LegacyCommands', {
            'EXECUTE': 'func_71515_b(' if eight else 'func_184881_a(net.minecraft.server.MinecraftServer server, ',
            'COMPARE': 'public int compareTo(Object value) { return compareTo((net.minecraft.command.ICommand)value); }' if v==(1,8) else '',
            'SENDER': 'event.sender' if eight else 'event.getSender()',
            'COMMAND': 'event.command' if eight else 'event.getCommand()',
        })
    else:
        imports = '''import net.minecraft.command.CommandSource;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;'''
        init = 'public LoginMod() { ' + bus + ' }'
        annotation = '@Mod("qlogin")'
        commands = render('ForgeCommands', {
            'REGISTER': 'net.minecraftforge.fml.event.server.FMLServerStartingEvent' if v < (1,16) else 'net.minecraftforge.event.RegisterCommandsEvent',
            'DISPATCHER': 'getCommandDispatcher' if v < (1,16) else 'getDispatcher',
        })
    return render('Forge', {
        'COMMANDS': commands, 'MOD': annotation, 'IMPORTS': imports, 'INIT': init,
        'PRIORITY': 'net.minecraftforge.' + ('fml.common.eventhandler' if classic else 'eventbus.api') + '.EventPriority',
        'SUBSCRIBE': 'net.minecraftforge.' + ('fml.common.eventhandler' if classic else 'eventbus.api') + '.SubscribeEvent',
        'TICK': 'net.minecraftforge.' + ('fml.common.gameevent' if game_event else 'event') + '.TickEvent',
        'LOGOUT': 'net.minecraftforge.' + ('fml.common.gameevent' if game_event else 'event.entity.player') + '.PlayerEvent',
        'PLAYER': 'net.minecraft.entity.player.' + player, 'P': player, 'T': text,
        'TEXT': 'net.minecraft.util.' + ('' if eight else 'text.') + text,
        'LEFT': 'event.player' if classic else 'event.getPlayer()',
        'CHAT': 'event.player' if eight else 'event.getPlayer()',
        'ACTOR': 'event.entityPlayer' if eight else 'event.getEntityPlayer()' if game_event else 'event.getPlayer()',
        'NAME':'func_70005_c_' if classic else 'func_195047_I_',
        'ADMIN': 'p.func_70003_b(4,"loginmod")' if classic else 'p.func_195051_bN().func_197034_c(4)',
        'UUID': ', new UUID(0L,0L)' if v >= (1,16) else '',
        'KICK': 'func_147360_c(line)' if v < (1,12) else 'func_194028_b(new '+text+'(line))',
        'TITLE': 'net.minecraft.network.play.server.' + ('SPacketTitle' if v < (1,14) else 'STitlePacket'),
        'Y': 'player.' + fields[1], 'POSITION': ','.join('player.'+k for k in fields), 'X': 'player.' + fields[0], 'Z': 'player.' + fields[2],
    })
