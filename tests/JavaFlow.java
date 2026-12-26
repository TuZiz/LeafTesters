import org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack;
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
        ready();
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
