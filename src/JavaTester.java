import java.util.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.title.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.scoreboard.ClientboundSetScorePacket;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.*;
import static org.geysermc.mcprotocollib.protocol.data.game.entity.player.PositionElement.*;
import org.geysermc.mcprotocollib.auth.GameProfile;
import org.geysermc.mcprotocollib.network.*;
import org.geysermc.mcprotocollib.network.event.session.*;
import org.geysermc.mcprotocollib.network.factory.ClientNetworkSessionFactory;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.*;
import org.geysermc.mcprotocollib.protocol.data.game.inventory.*;
import org.geysermc.mcprotocollib.protocol.data.game.item.*;
import org.geysermc.mcprotocollib.protocol.data.game.item.component.DataComponentTypes;
import org.geysermc.mcprotocollib.protocol.data.game.ResourcePackStatus;
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.*;
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.level.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.*;
import org.geysermc.geyser.platform.spigot.shaded.net.kyori.adventure.text.Component;
import org.geysermc.geyser.platform.spigot.shaded.net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.java.JavaAuthManager;
import net.raphimc.minecraftauth.msa.service.impl.DeviceCodeMsaAuthService;

public class JavaTester extends Tester {
    Session client;
    double x,y,z;
    float yaw,pitch;
    int window=-1,size,state;
    String title;
    volatile boolean closing;
    Map<Integer,String> buttons=new HashMap<>();
    public static void main(String[] args){new JavaTester().run(args);}
    static String plain(Component c){return c==null?"":PlainTextComponentSerializer.plainText().serialize(c);}
    void connect(String host,int port,boolean local)throws Exception{
        MinecraftProtocol protocol;
        if(local)protocol=new MinecraftProtocol(port==25975&&Boolean.getBoolean("qa.newIsland")?"LeafUIBuild":"LeafUITest");
        else{
            var a=JavaAuthManager.create(MinecraftAuth.createHttpClient()).login(DeviceCodeMsaAuthService::new,(java.util.function.Consumer<net.raphimc.minecraftauth.msa.model.MsaDeviceCode>)Tester::authorize);
            var p=a.getMinecraftProfile().getUpToDate();
            protocol=new MinecraftProtocol(new GameProfile(p.getId(),p.getName()),a.getMinecraftToken().getUpToDate().getToken());
        }
        check(protocol.getCodec().getProtocolVersion()==777);
        var c=ClientNetworkSessionFactory.factory().setAddress(host,port).setProtocol(protocol).create();
        client=c;
        c.addListener(new SessionAdapter(){
            public void packetReceived(Session s,Packet packet){receive(s,packet);}
            public void disconnected(DisconnectedEvent e){if(!closing)fail("Java disconnected");}
        });
        c.connect(false);
    }
    void command(String cmd){client.send(new ServerboundChatCommandPacket(cmd));}
    static ServerboundContainerClickPacket left(int id,int revision,int slot){
        return new ServerboundContainerClickPacket(id,revision,slot,ContainerActionType.CLICK_ITEM,ClickItemAction.LEFT_CLICK,null,Map.of());
    }
    void item(int slot,ItemStack stack){
        if(slot<0||slot>=size)return;
        buttons.remove(slot);
        if(stack==null||stack.getAmount()<1)return;
        var patch=stack.getDataComponentsPatch();
        if(patch==null)return;
        String name=plain(patch.get(DataComponentTypes.CUSTOM_NAME));
        if(name.isBlank())name=plain(patch.get(DataComponentTypes.ITEM_NAME));
        if(!clean(name).isBlank())buttons.put(slot,name);
    }
    static final List<String> IDS=new java.io.BufferedReader(new java.io.InputStreamReader(
        JavaTester.class.getResourceAsStream("/items.txt"),java.nio.charset.StandardCharsets.US_ASCII)).lines().toList();
    int inventoryRevision,sequence;
    boolean containerOpen;
    boolean hasView(){return containerOpen||super.hasView();}
    void inventory(int i,ItemStack stack){
        if(stack==null||stack.getAmount()<=0||stack.getId()==0){playerState.slot(i,null);return;}
        var patch=stack.getDataComponentsPatch();
        String name=patch==null?"":plain(patch.get(DataComponentTypes.CUSTOM_NAME));
        if(name.isBlank()&&patch!=null)name=plain(patch.get(DataComponentTypes.ITEM_NAME));
        int id=stack.getId();
        playerState.slot(i,new PlayerState.Item(id>=0&&id<IDS.size()?IDS.get(id):"java:"+id,stack.getAmount(),clean(name)));
    }
    void inventorySlot(int id,int index,ItemStack stack){
        int offset=id==0?9:id==window&&window>0?size:-1;
        if(offset>=0&&index>=offset&&index<offset+36)inventory((index-offset+9)%36,stack);
    }
    Packet action(String op,int i,int to){
        return switch(op){
            case "select"->new ServerboundSetCarriedItemPacket(i);
            case "use"->new ServerboundUseItemPacket(Hand.MAIN_HAND,++sequence,yaw,pitch);
            case "drop"->new ServerboundContainerClickPacket(0,inventoryRevision,36+i,ContainerActionType.DROP_ITEM,DropItemAction.DROP_FROM_SELECTED,null,Map.of());
            case "swap"->new ServerboundContainerClickPacket(0,inventoryRevision,i<9?36+i:i,
                ContainerActionType.MOVE_TO_HOTBAR_SLOT,MoveToHotbarAction.values()[to],null,Map.of());
            default->throw new IllegalArgumentException(op);
        };
    }
    void operate(String op,int i,int to){client.send(action(op,i,to));}
    synchronized void receive(Session s,Packet packet){
        switch(packet){
            case ClientboundSystemChatPacket p->{if(p.isOverlay())playerState.message("actionbar",plain(p.getContent()));else notice(plain(p.getContent()));}
            case ClientboundPlayerChatPacket p->playerState.message("chat",p.getUnsignedContent()==null?p.getContent():plain(p.getUnsignedContent()));
            case ClientboundDisguisedChatPacket p->playerState.message("chat",plain(p.getMessage()));
            case ClientboundSetActionBarTextPacket p->playerState.message("actionbar",plain(p.getText()));
            case ClientboundSetTitleTextPacket p->playerState.message("title",plain(p.getText()));
            case ClientboundSetSubtitleTextPacket p->playerState.message("subtitle",plain(p.getText()));
            case ClientboundBossEventPacket p->playerState.message("bossbar",plain(p.getTitle()));
            case ClientboundSetScorePacket p->playerState.message("score",p.getObjective()+" "+p.getOwner()+" "+p.getValue()+" "+plain(p.getDisplay()));
            case ClientboundSetHealthPacket p->{
                playerState.put("health",p.getHealth());playerState.put("food",p.getFood());playerState.put("saturation",p.getSaturation());
            }
            case ClientboundSetExperiencePacket p->{playerState.put("level",p.getLevel());playerState.put("xp",p.getExperience());}
            case ClientboundSetHeldSlotPacket p->{if(p.getSlot()>=0&&p.getSlot()<9)playerState.put("held",p.getSlot());}
            case ClientboundSetPlayerInventoryPacket p->inventory(p.getSlot(),p.getContents());
            case ClientboundPlayerPositionPacket p->{
                var v=p.getPosition();
                var r=p.getRelatives();
                x=(r.contains(X)?x:0)+v.getX();
                y=(r.contains(Y)?y:0)+v.getY();
                z=(r.contains(Z)?z:0)+v.getZ();
                yaw=(r.contains(Y_ROT)?yaw:0)+p.getYRot();
                pitch=(r.contains(X_ROT)?pitch:0)+p.getXRot();
                if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||!Float.isFinite(yaw)||!Float.isFinite(pitch)){
                    fail("invalid teleport "+r);return;
                }
                playerState.position(x,y,z);
                s.send(new ServerboundAcceptTeleportationPacket(p.getId(),x,y,z,yaw,pitch));
                // 26.3 includes the position in teleport ACK. Do not send a second move in the same tick.
                if(joined.getCount()>0)s.send(ServerboundPlayerLoadedPacket.INSTANCE);
                ready();
            }
            case ClientboundResourcePackPushPacket p->{
                event("资源包请求，纯协议客户端不加载 Java 资源包");
                s.send(new ServerboundResourcePackPacket(p.getId(),ResourcePackStatus.DECLINED));
            }
            case ClientboundOpenScreenPacket p->{
                containerOpen=true;clear();buttons.clear();title=plain(p.getTitle());
                String type=p.getType().name();
                size=type.matches("GENERIC_9X[1-6]")?9*Integer.parseInt(type.substring(type.length()-1)):0;
                window=size>0?p.getContainerId():-1;
            }
            case ClientboundContainerClosePacket p->{clear();containerOpen=false;window=-1;}
            case ClientboundContainerSetContentPacket p->{
                if(p.getContainerId()==0)inventoryRevision=p.getStateId();
                for(int i=0;i<p.getItems().length;i++)inventorySlot(p.getContainerId(),i,p.getItems()[i]);
                if(window<1||p.getContainerId()!=window)return;
                state=p.getStateId();buttons.clear();
                for(int i=0;i<Math.min(size,p.getItems().length);i++)item(i,p.getItems()[i]);
                publish();
            }
            case ClientboundContainerSetSlotPacket p->{
                if(p.getContainerId()==0)inventoryRevision=p.getStateId();
                inventorySlot(p.getContainerId(),p.getSlot(),p.getItem());
                if(window<1||p.getContainerId()!=window)return;
                state=p.getStateId();item(p.getSlot(),p.getItem());publish();
            }
            default->{}
        }
    }
    void publish(){
        int id=window,rev=state;
        show(title,buttons,i->client.send(left(id,rev,i)),()->{containerOpen=false;window=-1;client.send(new ServerboundContainerClosePacket(id));});
    }
    public void close(){closing=true;if(client!=null)client.disconnect("Done");}
    void test()throws Exception{
        var protocol=new MinecraftProtocol("LeafUITest");
        check(protocol.getCodec().getProtocolVersion()==777);
        var b=io.netty.buffer.Unpooled.buffer();
        try{left(4,7,13).serialize(b);var p=new ServerboundContainerClickPacket(b);
            check(p.getContainerId()==4&&p.getStateId()==7&&p.getSlot()==13&&!b.isReadable());
        }finally{b.release();}
        check(plain(Component.text("工业订单")).equals("工业订单"));
        check(ClientNetworkSessionFactory.factory().setAddress("127.0.0.1",25565).setProtocol(protocol).create()!=null);
        var patch=new org.geysermc.mcprotocollib.protocol.data.game.item.component.DataComponents(new HashMap<>());
        patch.put(DataComponentTypes.CUSTOM_NAME,Component.text("❖ 分类"));
        var inventory=new ItemStack[90];
        inventory[6]=inventory[58]=new ItemStack(1,1,patch);
        receive(null,new ClientboundOpenScreenPacket(1,ContainerType.GENERIC_9X6,Component.text("星辰交易所")));
        receive(null,new ClientboundContainerSetContentPacket(1,4,inventory,null));
        expect("星辰交易所");button("❖ 分类");check(buttons.size()==1&&buttons.containsKey(6));
        receive(null,new ClientboundContainerClosePacket(1));
        var bag=new ItemStack[46];bag[36]=new ItemStack(1,3);
        receive(null,new ClientboundContainerSetContentPacket(0,12,bag,null));
        receive(null,new ClientboundSetHealthPacket(18,19,3));
        receive(null,new ClientboundSetTitleTextPacket(Component.text("测试")));
        check(((ServerboundContainerClickPacket)action("swap",0,1)).getSlot()==36);
        for(String op:List.of("select","use","swap","drop")){
            var buf=io.netty.buffer.Unpooled.buffer();
            try{((org.geysermc.mcprotocollib.protocol.codec.MinecraftPacket)action(op,0,1)).serialize(buf);check(buf.isReadable());}
            finally{buf.release();}
        }
        JavaAuthManager.create(MinecraftAuth.createHttpClient());
        event("Java "+protocol.getCodec().getMinecraftVersion()+" / 777");
    }
}
