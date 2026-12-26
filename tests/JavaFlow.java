import java.util.*;
import org.cloudburstmc.math.vector.*;
import org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack;
import org.geysermc.mcprotocollib.protocol.data.game.entity.metadata.*;
import org.geysermc.mcprotocollib.protocol.data.game.entity.metadata.type.ObjectEntityMetadata;
import org.geysermc.mcprotocollib.protocol.data.game.entity.type.EntityType;
import org.geysermc.mcprotocollib.protocol.data.game.level.block.BlockChangeEntry;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundBlockUpdatePacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.*;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.title.*;
import org.geysermc.geyser.platform.spigot.shaded.net.kyori.adventure.text.Component;

class JavaFlow extends JavaTester {
    final ItemStack[] inventory=new ItemStack[46];
    public static void main(String[] args){new JavaFlow().run(args);}
    void command(String cmd){
        check(cmd.equals("orders"));
        notice("工业订单 · 尚未取得供货资格");
    }
    void connect(String host,int port,boolean local){
        inventory[36]=new ItemStack(IDS.indexOf("minecraft:paper"),3);
        receive(null,new ClientboundContainerSetContentPacket(0,5,inventory,null));
        synchronized(this){world.correct(Vector3d.from(0,64,0),0,0);}
        receive(null,new ClientboundAddEntityPacket(42,UUID.randomUUID(),EntityType.VILLAGER,0,64,3,0,0,0));
        receive(null,new ClientboundSetEntityDataPacket(42,new EntityMetadata[]{
            new ObjectEntityMetadata<>(2,MetadataTypes.OPTIONAL_COMPONENT,Optional.of(Component.text("§e守卫")))}));
        ready();
    }
    int uses;
    void sendWorld(Packet packet){
        var buf=io.netty.buffer.Unpooled.buffer();
        try{
            ((org.geysermc.mcprotocollib.protocol.codec.MinecraftPacket)packet).serialize(buf);
            if(packet instanceof ServerboundMovePlayerPosRotPacket){
                var movement=new ServerboundMovePlayerPosRotPacket(buf);
                check(Math.abs(movement.getZ()-world.pos.getZ())<.001);
            }else if(packet instanceof ServerboundUseItemOnPacket){
                var p=new ServerboundUseItemOnPacket(buf);
                check(p.getCursorY()==1&&p.getPosition().equals(Vector3i.from(1,64,1)));
                boolean place=uses++>0;
                receive(null,new ClientboundBlockUpdatePacket(new BlockChangeEntry(p.getPosition().add(0,place?1:0,0),place?9:5)));
            }else if(packet instanceof ServerboundPlayerActionPacket){
                var p=new ServerboundPlayerActionPacket(buf);
                if(p.getAction().name().equals("FINISH_DIGGING"))
                    receive(null,new ClientboundBlockUpdatePacket(new BlockChangeEntry(p.getPosition(),0)));
            }else if(packet instanceof ServerboundInteractPacket){
                check(new ServerboundInteractPacket(buf).getEntityId()==42);
                receive(null,new ClientboundSetTitleTextPacket(Component.text("欢迎")));
                show("对话",Map.of(2,"接取任务"),i->{check(i==2);notice("已接取");},()->{});
            }
        }finally{buf.release();}
    }
    void operate(String op,int i,int to){
        check(action(op,i,to)!=null);
        Thread.startVirtualThread(()->{
            int slot=i<9?i+36:i;
            var stack=inventory[slot];
            switch(op){
                case "select"->{return;}
                case "swap"->{inventory[slot]=inventory[36+to];inventory[36+to]=stack;}
                case "use","drop"->{
                    if(op.equals("use"))receive(null,new ClientboundSetActionBarTextPacket(Component.text("兑换成功")));
                    inventory[slot]=new ItemStack(stack.getId(),stack.getAmount()-1);
                }
            }
            receive(null,new ClientboundContainerSetContentPacket(0,6,inventory,null));
        });
    }
}
