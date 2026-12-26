import java.util.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.*;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.cloudburstmc.math.vector.*;
import org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataTypes;
import org.cloudburstmc.protocol.bedrock.data.inventory.transaction.InventoryTransactionType;
import org.cloudburstmc.protocol.common.SimpleDefinitionRegistry;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;

class BedrockFlow extends BedrockTester {
    public static void main(String[] args){new BedrockFlow().run(args);}
    void command(String cmd){
        check(cmd.equals("orders"));
        notice("工业订单 · 尚未取得供货资格");
    }
    void connect(String host,int port,boolean local){
        position=Vector3f.from(0,65.62,0);rotation=Vector3f.ZERO;
        synchronized(this){coordinates();}
        var npc=new AddEntityPacket();npc.setRuntimeEntityId(42);npc.setUniqueEntityId(412);
        npc.setPosition(Vector3f.from(0,64,3));npc.setIdentifier("minecraft:villager");
        npc.getMetadata().put(EntityDataTypes.NAME,"§e守卫");handlePacket(npc);
        var stacks=new ArrayList<>(Collections.nCopies(36,ItemData.AIR));
        stacks.set(0,ItemData.builder().definition(new SimpleItemDefinition("minecraft:paper",1,false))
            .count(3).usingNetId(true).netId(12).build());
        var content=new InventoryContentPacket();content.setContents(stacks);handlePacket(content);
        ready();
    }
    static ItemStackResponseSlot result(int i,int n){
        return new ItemStackResponseSlot(i,i,n,n==0?0:12,"",0,"");
    }
    int uses,dialogs;
    void change(Vector3i key,int state){
        var p=new UpdateBlockPacket();p.setBlockPosition(key);p.setDefinition(BLOCKS.getDefinition(state));handlePacket(p);
    }
    BedrockPacket roundTrip(BedrockPacket packet){
        var codec=Bedrock_v2259.CODEC;
        var helper=codec.createHelper();
        helper.setBlockDefinitions(BLOCKS);
        helper.setItemDefinitions(SimpleDefinitionRegistry.<ItemDefinition>builder().add(bag[0].getDefinition()).build());
        var buf=io.netty.buffer.Unpooled.buffer();
        try{
            codec.tryEncode(helper,buf,packet);
            var copy=codec.tryDecode(helper,buf,codec.getPacketDefinition(packet.getClass()).getId());
            check(!buf.isReadable());return copy;
        }catch(Exception ex){throw new AssertionError(ex);}
        finally{buf.release();}
    }
    void send(BedrockPacket packet){
        if(packet instanceof PlayerAuthInputPacket){
            var p=(PlayerAuthInputPacket)roundTrip(packet);
            check(p.getPosition().distance(position)<.001);
            for(var a:p.getPlayerActions())if(a.getAction().name().equals("BLOCK_PREDICT_DESTROY"))change(a.getBlockPosition(),0);
            return;
        }
        if(packet instanceof InventoryTransactionPacket tx&&tx.getTransactionType()==InventoryTransactionType.ITEM_USE_ON_ENTITY){
            var hit=(InventoryTransactionPacket)roundTrip(tx);
            check(hit.getRuntimeEntityId()==42&&hit.getActionType()==0);
            if(dialogs++==0){
                var p=new NpcDialoguePacket();p.setUniqueEntityId(412);p.setAction(NpcDialoguePacket.Action.OPEN);
                p.setNpcName("守卫");p.setDialogue("欢迎");p.setSceneName("start");
                p.setActionJson("[{\"button_name\":\"离开\"},{\"button_name\":\"接取任务\"}]");handlePacket(p);
            }else form(9,"{\"type\":\"modal\",\"title\":\"守卫\",\"content\":\"欢迎\",\"button1\":\"接取任务\",\"button2\":\"离开\"}");
            return;
        }
        if(packet instanceof NpcRequestPacket){
            var p=(NpcRequestPacket)roundTrip(packet);
            check(p.getRuntimeEntityId()==42&&p.getActionType()==1&&p.getSceneName().equals("start"));
            notice("已接取");return;
        }
        if(packet instanceof ModalFormResponsePacket){
            var p=(ModalFormResponsePacket)roundTrip(packet);check(p.getFormData().strip().equals("true"));notice("已接取");return;
        }
        if(packet instanceof InventoryTransactionPacket tx&&tx.getActionType()==0){
            var p=(InventoryTransactionPacket)roundTrip(tx);
            check(p.getBlockFace()==1&&p.getBlockPosition().equals(Vector3i.from(1,64,1)));
            boolean place=uses++>0;
            change(p.getBlockPosition().add(0,place?1:0,0),place?9:5);return;
        }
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
