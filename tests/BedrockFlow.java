import java.util.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.*;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.cloudburstmc.math.vector.Vector3f;

class BedrockFlow extends BedrockTester {
    public static void main(String[] args){new BedrockFlow().run(args);}
    void command(String cmd){
        check(cmd.equals("orders"));
        notice("工业订单 · 尚未取得供货资格");
    }
    void connect(String host,int port,boolean local){
        position=Vector3f.ZERO;
        var stacks=new ArrayList<>(Collections.nCopies(36,ItemData.AIR));
        stacks.set(0,ItemData.builder().definition(new SimpleItemDefinition("minecraft:paper",1,false))
            .count(3).usingNetId(true).netId(12).build());
        var content=new InventoryContentPacket();content.setContents(stacks);handlePacket(content);
        ready();
    }
    static ItemStackResponseSlot result(int i,int n){
        return new ItemStackResponseSlot(i,i,n,n==0?0:12,"",0,"");
    }
    void send(BedrockPacket packet){
        if(packet instanceof MobEquipmentPacket)return;
        Thread.startVirtualThread(()->{
            if(packet instanceof InventoryTransactionPacket){
                var banner=new SetTitlePacket();banner.setType(SetTitlePacket.Type.ACTIONBAR);banner.setText("兑换成功");handlePacket(banner);
                var slot=new InventorySlotPacket();slot.setSlot(0);slot.setItem(bag[0].toBuilder().count(2).build());handlePacket(slot);
                return;
            }
            var t=transfer;
            var slots=t.target()<0?List.of(result(t.source(),1)):
                List.of(result(t.source(),0),result(t.target(),2));
            var group=new ItemStackResponseContainer(ContainerSlotType.HOTBAR,slots,new FullContainerName(ContainerSlotType.HOTBAR,null));
            var response=new ItemStackResponsePacket();
            var status=Boolean.getBoolean("reject")?ItemStackResponseStatus.ERROR:ItemStackResponseStatus.OK;
            response.getEntries().add(new ItemStackResponse(status,t.id(),List.of(group)));
            handlePacket(response);
        });
    }
}
