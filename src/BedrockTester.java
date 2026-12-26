import com.google.gson.*;
import java.util.*;
import org.cloudburstmc.protocol.bedrock.data.definitions.BlockDefinition;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataTypes;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleBlockDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.inventory.transaction.*;
import java.util.concurrent.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import org.cloudburstmc.netty.channel.nethernet.*;
import org.cloudburstmc.netty.channel.nethernet.config.NetherChannelOption;
import org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetHTTPClientSignaling;
import org.cloudburstmc.netty.util.nethernet.*;
import org.cloudburstmc.protocol.bedrock.*;
import org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.cloudburstmc.protocol.bedrock.data.*;
import org.cloudburstmc.protocol.bedrock.data.auth.*;
import org.cloudburstmc.protocol.bedrock.data.command.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.*;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.*;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockClientInitializer;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.*;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.common.*;
import org.cloudburstmc.math.vector.*;
import org.geysermc.geyser.network.bedrock.nethernet.codec.NetherNetFrameCodec;
import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;
import net.raphimc.minecraftauth.msa.service.impl.DeviceCodeMsaAuthService;
import org.jose4j.jws.JsonWebSignature;

public class BedrockTester extends Tester implements BedrockPacketHandler {
    static final int VERSION=2259;
    static final String GAME="1.26.71";
    BedrockClientSession session;
    EventLoopGroup group;
    Channel channel;
    LoginPacket login;
    UUID player;
    long entity,tick;
    Vector3f position,rotation;
    int window=-1,request=-1;
    final Map<Integer,ItemData> items=new TreeMap<>();
    volatile boolean closing;
    public static void main(String[] args)throws Exception{
        if(args.length==3&&args[0].equals("probe")){
            var result=NetherNetHTTPClientSignaling.probe(new java.net.InetSocketAddress(args[1],Integer.parseInt(args[2])),settings()).get(12,TimeUnit.SECONDS);
            check(result.motd()!=null);
            System.out.println("NetherNet OK "+result.scheme());
            return;
        }
        new BedrockTester().run(args);
    }

    static String skin(KeyPair pair,String address,UUID device)throws Exception{
        var v=new TreeMap<String,Object>();
        v.put("GameVersion",GAME);v.put("ServerAddress",address);
        v.put("DeviceId",device.toString());v.put("DeviceOS",7);v.put("DeviceModel","Windows");
        v.put("ClientRandomId",new SecureRandom().nextLong());v.put("LanguageCode","zh_CN");
        v.put("CurrentInputMode",1);v.put("DefaultInputMode",1);v.put("UIProfile",0);v.put("GuiScale",-1);
        v.put("SelfSignedId",UUID.randomUUID().toString());v.put("ThirdPartyNameOnly",false);
        v.put("SkinId","Standard_Custom");v.put("SkinImageWidth",64);v.put("SkinImageHeight",64);
        byte[] pixels=new byte[64*64*4];Arrays.fill(pixels,(byte)255);
        v.put("SkinData",Base64.getEncoder().encodeToString(pixels));
        v.put("SkinResourcePatch",Base64.getEncoder().encodeToString("{\"geometry\":{\"default\":\"geometry.humanoid.custom\"}}".getBytes(StandardCharsets.UTF_8)));
        for(String k:List.of("SkinGeometryData","CapeData","CapeId","SkinAnimationData","PlatformOnlineId","PlatformOfflineId","PlayFabId"))v.put(k,"");
        for(String k:List.of("PremiumSkin","PersonaSkin","CapeOnClassicSkin","TrustedSkin","IsEditorMode","OverrideSkin"))v.put(k,false);
        for(String k:List.of("AnimatedImageData","PersonaPieces","PieceTintColors"))v.put(k,List.of());
        v.put("CapeImageWidth",0);v.put("CapeImageHeight",0);v.put("ArmSize","wide");v.put("SkinColor","#ffffff");
        var jws=new JsonWebSignature();
        jws.setAlgorithmHeaderValue("ES384");jws.setHeader("x5u",Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        jws.setKey(pair.getPrivate());jws.setPayload(new Gson().toJson(v));return jws.getCompactSerialization();
    }
    static org.cloudburstmc.netty.channel.nethernet.signaling.HttpSignalingSettings settings(){
        return org.cloudburstmc.netty.channel.nethernet.signaling.HttpSignalingSettings.DEFAULT
            .withClientInfo(new org.cloudburstmc.netty.channel.nethernet.signaling.ClientInfo(GAME,VERSION,7));
    }
    static NetherNetHTTPClientSignaling signaling(){
        return new NetherNetHTTPClientSignaling(settings());
    }
    void connect(String host,int port,boolean local)throws Exception{
        check(!local&&Bedrock_v2259.CODEC.getProtocolVersion()==VERSION);
        TokenTrust serverTrust=TokenTrust.MINECRAFT_AUTH;
        if("127.0.0.1".equals(host)&&port==25976){
            var encoded=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("qa-server","qa-public.der"));
            var publicKey=KeyFactory.getInstance("EC").generatePublic(new java.security.spec.X509EncodedKeySpec(encoded));
            serverTrust=TokenTrust.pinnedTo(publicKey);
            event("QA server key pinned");
        }
        String mode=System.getProperty("leaf.qa.login","once");
        boolean cached=mode.equals("remember")||mode.equals("renew")||mode.equals("cached");
        if(cached)check(host.equals("127.0.0.1")&&port==25976);
        BedrockAuthManager auth=null;
        if(mode.equals("remember")||mode.equals("cached")){
            try{auth=BedrockCache.load(GAME);}
            catch(Exception bad){event("CACHE unavailable, use renew");throw new java.io.IOException();}
        }
        if(mode.equals("cached")&&auth==null)throw new java.io.IOException();
        boolean reused=auth!=null;
        event(reused?"AUTH local cache":"AUTH Microsoft");
        if(!reused)auth=BedrockAuthManager.create(MinecraftAuth.createHttpClient(),GAME)
            .login(DeviceCodeMsaAuthService::new,(java.util.function.Consumer<net.raphimc.minecraftauth.msa.model.MsaDeviceCode>)Tester::authorize);
        event("AUTH Minecraft");
        net.raphimc.minecraftauth.bedrock.model.MinecraftMultiplayerToken token;
        try{token=auth.getMinecraftMultiplayerToken().getUpToDate();}
        catch(Exception e){
            if(reused)event("CACHE refresh failed, retry or use renew");
            throw e;
        }
        if(cached){
            try{BedrockCache.save(auth);event("CACHE saved");}
            catch(Exception e){event("WARN CACHE write failed");}
        }
        player=token.getUuid();
        var key=auth.getSessionKeyPair();
        login=new LoginPacket();login.setProtocolVersion(VERSION);
        login.setAuthPayload(new TokenPayload(token.getToken(),AuthType.FULL));
        login.setClientJwt(skin(key,host+":"+port,auth.getDeviceId()));
        var identity=OperatorIdentity.fromToken(key,token.getToken(),host);
        group=new NioEventLoopGroup(1);
        var bootstrap=new Bootstrap().group(group)
            .channelFactory(NetherNetChannelFactory.client(signaling()))
            .option(NetherChannelOption.NETHER_CLIENT_IDENTITY,identity)
            .option(NetherChannelOption.NETHER_CLIENT_SERVER_TRUST,serverTrust)
            .option(NetherChannelOption.NETHER_CLIENT_MAX_HANDSHAKE_ATTEMPTS,1)
            .handler(initializer());
        event("CONNECT NetherNet");
        var result=bootstrap.connect(host,port);channel=result.channel();
        check(result.await(40,TimeUnit.SECONDS));if(!result.isSuccess())throw new java.io.IOException("NetherNet",result.cause());
    }
    BedrockClientInitializer initializer(){
        return new BedrockClientInitializer(){
            protected void preInitChannel(Channel c){
                c.attr(PacketDirection.ATTRIBUTE).set(PacketDirection.SERVER_BOUND);
                c.pipeline().addLast("nethernet-frame-codec",NetherNetFrameCodec.INSTANCE)
                    .addLast("compression-codec",new CompressionCodec(new SimpleCompressionStrategy(new NoopCompression()),false));
            }
            protected void initPacketCodec(Channel c){c.pipeline().addLast("bedrock-packet-codec",new BedrockPacketCodec_v3());}
            protected BedrockPeer createPeer(Channel c){
                return new BedrockPeer(c,this::createSession){public int getRakVersion(){return 11;}};
            }
            protected void initSession(BedrockClientSession s){
                event("SESSION NetherNet");session=s;s.setCodec(Bedrock_v2259.CODEC);s.getPeer().getCodecHelper().setBlockDefinitions(BLOCKS);s.setPacketHandler(BedrockTester.this);
                var req=new RequestNetworkSettingsPacket();req.setProtocolVersion(VERSION);s.sendPacketImmediately(req);
            }
        };
    }
    public void onDisconnect(CharSequence reason){if(!closing)fail("Bedrock disconnected");}
    public void close(){
        closing=true;
        if(channel!=null)channel.close().awaitUninterruptibly(2000);
        if(group!=null)group.shutdownGracefully(0,2,TimeUnit.SECONDS).awaitUninterruptibly(2500);
    }
    void send(BedrockPacket p){session.sendPacket(p);}
    void command(String cmd){
        var p=new CommandRequestPacket();p.setCommand("/"+cmd);
        p.setCommandOriginData(new CommandOriginData(CommandOriginType.PLAYER,player,UUID.randomUUID().toString(),entity));
        send(p);
    }
    static ModalFormResponsePacket answer(int id,int index){
        var p=new ModalFormResponsePacket();p.setFormId(id);
        if(index<0)p.setCancelReason(Optional.of(ModalFormCancelReason.USER_CLOSED));
        else{p.setCancelReason(Optional.empty());p.setFormData(index+"\n");}
        return p;
    }
    void form(int id,String json){
        var obj=JsonParser.parseString(json).getAsJsonObject();
        npcId=Long.MIN_VALUE;
        if(obj.has("content")&&obj.get("content").isJsonPrimitive())playerState.message("dialogue",obj.get("content").getAsString());
        String title=obj.get("title").getAsString();
        var buttons=new TreeMap<Integer,String>();
        if("form".equals(obj.get("type").getAsString())){
            var array=obj.getAsJsonArray("buttons");
            for(int i=0;i<array.size();i++)buttons.put(i,array.get(i).getAsJsonObject().get("text").getAsString());
        }
        if("modal".equals(obj.get("type").getAsString())){
            buttons.put(0,obj.get("button1").getAsString());buttons.put(1,obj.get("button2").getAsString());
            show(title,buttons,i->{var reply=answer(id,i);reply.setFormData(i==0?"true\n":"false\n");send(reply);},()->send(answer(id,-1)));
        }else show(title,buttons,i->send(answer(id,i)),()->send(answer(id,-1)));
    }
    static ItemStackRequestSlotData slot(ContainerSlotType type,int i,int id){
        return new ItemStackRequestSlotData(type,i,id,new FullContainerName(type,null));
    }
    static ItemStackRequestPacket take(int req,int i,int netId,int count){
        var action=new TakeAction(count,slot(ContainerSlotType.LEVEL_ENTITY,i,netId),slot(ContainerSlotType.CURSOR,0,0));
        var p=new ItemStackRequestPacket();
        p.getRequests().add(new ItemStackRequest(req,new ItemStackRequestAction[]{action},new String[0]));
        return p;
    }
    void chest(){
        int id=window;
        var names=new TreeMap<Integer,String>();
        items.forEach((i,it)->{
            if(it==null||it.isNull()||it.getTag()==null)return;
            String name=it.getTag().getCompound("display").getString("Name","");
            if(!clean(name).isBlank())names.put(i,name);
        });
        show("箱子",names,i->{
            var it=items.get(i);check(window==id&&it!=null&&it.getNetId()>0);
            send(take(request,i,it.getNetId(),it.getCount()));request-=2;
        },()->{
            var p=new ContainerClosePacket();p.setId((byte)id);p.setType(ContainerType.CONTAINER);
            window=-1;containerOpen=false;send(p);
        });
    }
    final Set<UUID> pending=new HashSet<>();
    final Map<UUID,Download> downloads=new HashMap<>();
    static class Download{
        final ResourcePackDataInfoPacket info;
        final MessageDigest digest;
        int index;
        long length;
        Download(ResourcePackDataInfoPacket p)throws Exception{
            info=p;digest=MessageDigest.getInstance("SHA-256");
            check(p.getChunkCount()>0&&p.getChunkCount()<=65536&&p.getCompressedPackSize()<=536870912);
        }
        ResourcePackChunkRequestPacket next(){
            var r=new ResourcePackChunkRequestPacket();r.setPackId(info.getPackId());r.setPackVersion(info.getPackVersion());r.setChunkIndex(index);return r;
        }
        boolean accept(ResourcePackChunkDataPacket p){
            check(p.getChunkIndex()==index&&info.getPackId().equals(p.getPackId()));
            length+=p.getData().readableBytes();check(length<=info.getCompressedPackSize());
            digest.update(p.getData().nioBuffer());
            if(++index<info.getChunkCount())return false;
            check(length==info.getCompressedPackSize()&&MessageDigest.isEqual(digest.digest(),info.getHash()));return true;
        }
    }
    void packs(ResourcePackClientResponsePacket.Status status,List<String> ids){
        var p=new ResourcePackClientResponsePacket();p.setStatus(status);p.getPackIds().addAll(ids);send(p);
    }
    // Retain wire IDs even when no local block palette is installed.
    static final DefinitionRegistry<BlockDefinition> BLOCKS=new DefinitionRegistry<>(){
        public BlockDefinition getDefinition(int id){return ()->id;}
        public boolean isRegistered(BlockDefinition d){return d!=null;}
    };
    boolean priorSneak,teleported;
    long lastInput;
    synchronized void heartbeat(){
        if(position==null||closing||System.nanoTime()-lastInput<TimeUnit.MILLISECONDS.toNanos(42))return;
        input(Vector3f.ZERO,false,false,true,null);
    }
    void motion(Vector3d delta,boolean forward,boolean jumping,boolean ground){
        position=world.pos.add(0,1.62,0).toFloat();
        rotation=Vector3f.from(world.pitch,world.yaw,world.yaw);
        input(delta.toFloat(),forward,jumping,ground,null);
    }
    void input(Vector3f delta,boolean forward,boolean jumping,boolean ground,PlayerBlockActionData block){
        var p=new PlayerAuthInputPacket();
        p.setPosition(position);p.setRotation(rotation);p.setTick(++tick);p.setDelta(delta);
        var motion=forward?Vector2f.UNIT_Y:Vector2f.ZERO;
        p.setMotion(motion);p.setAnalogMoveVector(motion);p.setRawMoveVector(motion);
        var flags=p.getInputData();
        if(forward)flags.add(PlayerAuthInputData.UP);
        if(ground)flags.add(PlayerAuthInputData.VERTICAL_COLLISION);
        if(jumping){flags.add(PlayerAuthInputData.START_JUMPING);flags.add(PlayerAuthInputData.JUMPING);}
        if(teleported){flags.add(PlayerAuthInputData.HANDLE_TELEPORT);teleported=false;}
        if(world.sneak)flags.add(PlayerAuthInputData.SNEAKING);
        if(priorSneak!=world.sneak)flags.add(world.sneak?PlayerAuthInputData.START_SNEAKING:PlayerAuthInputData.STOP_SNEAKING);
        priorSneak=world.sneak;
        if(block!=null){flags.add(PlayerAuthInputData.PERFORM_BLOCK_ACTIONS);p.getPlayerActions().add(block);}
        double yaw=Math.toRadians(rotation.getY()),pitch=Math.toRadians(rotation.getX());
        p.setInteractRotation(Vector2f.from(rotation.getX(),rotation.getY()));
        p.setCameraOrientation(Vector3f.from(-Math.sin(yaw)*Math.cos(pitch),-Math.sin(pitch),Math.cos(yaw)*Math.cos(pitch)));
        p.setInputMode(InputMode.MOUSE);p.setInputInteractionModel(InputInteractionModel.CROSSHAIR);p.setPlayMode(ClientPlayMode.NORMAL);
        lastInput=System.nanoTime();send(p);
    }
    InventoryTransactionPacket hand(){
        int selected=playerState.values.getOrDefault("held",0d).intValue();
        Scenario.require(bag[selected]!=null,"背包尚未同步，请先 select 快捷格");
        return (InventoryTransactionPacket)action("use",selected,0);
    }
    void interact(long id){
        var p=hand();p.setTransactionType(InventoryTransactionType.ITEM_USE_ON_ENTITY);
        p.setRuntimeEntityId(id);p.setActionType(0);p.setClickPosition(Vector3f.from(0,.8f,0));send(p);
    }
    final Map<Vector3i,Integer> blockIds=new LinkedHashMap<>();
    void updateBlock(Vector3i pos,BlockDefinition definition){
        if(definition==null)return;
        if(blockIds.size()>=4096)blockIds.remove(blockIds.keySet().iterator().next());
        blockIds.put(pos,definition.getRuntimeId());world.changed(pos,definition.getRuntimeId());
    }
    void blockAction(String action,Vector3i pos,int side,Vector3d hit){
        if(action.equals("use")){
            var p=hand();p.setActionType(0);p.setBlockPosition(pos);p.setBlockFace(side);p.setClickPosition(hit.toFloat());
            p.setBlockDefinition(BLOCKS.getDefinition(blockIds.getOrDefault(pos,0)));send(p);
        }else{
            var b=new PlayerBlockActionData();b.setBlockPosition(pos);b.setFace(side);
            b.setAction(switch(action){
                case "start"->PlayerActionType.START_BREAK;
                case "finish"->PlayerActionType.BLOCK_PREDICT_DESTROY;
                default->PlayerActionType.ABORT_BREAK;
            });
            input(Vector3f.ZERO,false,false,true,b);
        }
    }
    long npcId=Long.MIN_VALUE;
    void npc(NpcDialoguePacket p){
        if(p.getAction()==NpcDialoguePacket.Action.CLOSE){
            if(npcId==p.getUniqueEntityId()){clear();npcId=Long.MIN_VALUE;}
            return;
        }
        npcId=p.getUniqueEntityId();
        var choices=new TreeMap<Integer,String>();
        String json=p.getActionJson();
        if(json!=null&&!json.isBlank()){
            var raw=JsonParser.parseString(json);
            if(raw.isJsonArray()){
                int i=0;
                for(var entry:raw.getAsJsonArray()){
                    var obj=entry.getAsJsonObject();
                    for(String key:List.of("button_name","buttonName","name"))if(obj.has(key)&&obj.get(key).isJsonPrimitive()){
                        choices.put(i,obj.get(key).getAsString());break;
                    }
                    i++;
                }
            }
        }
        playerState.message("dialogue",p.getDialogue());
        show(Objects.toString(p.getNpcName(),""),choices,i->answerNpc(p,i),()->answerNpc(p,-1));
    }
    void answerNpc(NpcDialoguePacket p,int index){
        var actor=world.actors.values().stream().filter(a->a.unique()==p.getUniqueEntityId()).findFirst()
            .orElseThrow(()->new IllegalStateException("对话实体已离开"));
        var reply=new NpcRequestPacket();reply.setRuntimeEntityId(actor.id());
        reply.setRequestType(index<0?NpcRequestType.EXECUTE_CLOSING_COMMANDS:NpcRequestType.EXECUTE_COMMAND_ACTION);
        reply.setSceneName(Objects.toString(p.getSceneName(),""));reply.setCommand("");reply.setActionType(Math.max(0,index));
        npcId=Long.MIN_VALUE;send(reply);
    }
    void actorMove(long id,Vector3f position){
        var actor=world.actors.get(id);
        if(actor!=null)world.update(id,null,position.toDouble().sub(0,actor.type().equals("player")?1.62:0,0));
    }

    final ItemData[] bag=new ItemData[36];
    record Pending(int id,int source,int target,ItemData from,ItemData to){}
    Pending transfer;
    boolean containerOpen;
    boolean hasView(){return containerOpen||super.hasView();}
    void inventory(int i,ItemData it){
        if(i<0||i>=36)return;
        if(it==null||it.isNull()||it.getCount()<1){
            bag[i]=ItemData.AIR;playerState.slot(i,null);return;
        }
        bag[i]=it;
        String name=it.getTag()==null?"":it.getTag().getCompound("display").getString("Name","");
        playerState.slot(i,new PlayerState.Item(it.getDefinition().getIdentifier(),it.getCount(),clean(name)));
    }
    ItemStackRequestSlotData bagSlot(int i){
        var it=bag[i];
        check(it.isNull()||it.getNetId()>0);
        return slot(i<9?ContainerSlotType.HOTBAR:ContainerSlotType.INVENTORY,i,it.isNull()?0:it.getNetId());
    }
    BedrockPacket action(String op,int i,int to){
        if(op.equals("select")){
            var p=new MobEquipmentPacket();p.setRuntimeEntityId(entity);p.setContainerId(0);
            p.setItem(bag[i]);p.setHotbarSlot(i);p.setInventorySlot(i);return p;
        }
        if(op.equals("use")){
            var p=new InventoryTransactionPacket();
            p.setTransactionType(InventoryTransactionType.ITEM_USE);p.setActionType(1);
            p.setBlockPosition(Vector3i.ZERO);p.setBlockFace(-1);p.setHotbarSlot(i);
            p.setItemInHand(bag[i]);p.setPlayerPosition(position);p.setClickPosition(Vector3f.ZERO);
            p.setBlockDefinition(new SimpleBlockDefinition("minecraft:air",0,org.cloudburstmc.nbt.NbtMap.EMPTY));
            p.setTriggerType(ItemUseTransaction.TriggerType.PLAYER_INPUT);
            p.setClientInteractPrediction(ItemUseTransaction.PredictedResult.FAILURE);
            p.setHand(HandSlot.MAINHAND);return p;
        }
        ItemStackRequestAction action=op.equals("drop")?new DropAction(1,bagSlot(i),false):new SwapAction(bagSlot(i),bagSlot(to));
        var packet=new ItemStackRequestPacket();
        packet.getRequests().add(new ItemStackRequest(request,new ItemStackRequestAction[]{action},new String[0]));
        return packet;
    }
    void operate(String op,int i,int to){
        var packet=action(op,i,to);
        if(packet instanceof ItemStackRequestPacket){
            check(transfer==null);
            transfer=new Pending(request,i,op.equals("drop")?-1:to,bag[i],bag[to]);
            request-=2;
        }
        send(packet);
    }
    void response(org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.ItemStackResponse reply){
        event("STACK "+reply.getResult());
        var t=transfer;
        if(t==null||reply.getRequestId()!=t.id)return;
        transfer=null;
        // v2259 status-based responses leave the legacy success flag false.
        if(reply.getResult()!=org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.response.ItemStackResponseStatus.OK){fail("背包操作被拒绝 "+reply.getResult());return;}
        for(var group:reply.getContainers()){
            if(!Set.of(ContainerSlotType.HOTBAR,ContainerSlotType.INVENTORY,ContainerSlotType.HOTBAR_AND_INVENTORY).contains(group.getContainer()))continue;
            for(var slot:group.getItems()){
                int i=slot.getSlot();
                if(i!=t.source&&i!=t.target)continue;
                ItemData original=t.target<0||i==t.target?t.from:t.to;
                if(slot.getCount()==0)inventory(i,ItemData.AIR);
                else if(!original.isNull()&&slot.getStackNetworkId()==original.getNetId())
                    inventory(i,original.toBuilder().count(slot.getCount()).build());
            }
        }
        notifyAll();
    }
    void attributes(UpdateAttributesPacket p){
        if(p.getRuntimeEntityId()!=entity)return;
        for(var attr:p.getAttributes()){
            String name=switch(attr.getName()){
                case "minecraft:health"->"health";
                case "minecraft:player.hunger"->"food";
                case "minecraft:player.saturation"->"saturation";
                case "minecraft:player.level"->"level";
                case "minecraft:player.experience"->"xp";
                default->null;
            };
            if(name!=null)playerState.put(name,attr.getValue());
        }
    }
    void coordinates(){world.correct(position.toDouble().sub(0,1.62,0),rotation.getY(),rotation.getX());}

    boolean pendingAction(){return transfer!=null;}
    public synchronized PacketSignal handlePacket(BedrockPacket packet){
        try{
            switch(packet){
                case TextPacket p->{
                    switch(p.getType()){
                        case SYSTEM,RAW->notice(p.getMessage());
                        case TIP,POPUP,JUKEBOX_POPUP->playerState.message("actionbar",p.getMessage());
                        default->playerState.message("chat",p.getMessage());
                    }
                }
                case SetTitlePacket p->{
                    switch(p.getType()){
                        case TITLE,TITLE_JSON->playerState.message("title",p.getText());
                        case SUBTITLE,SUBTITLE_JSON->playerState.message("subtitle",p.getText());
                        case ACTIONBAR,ACTIONBAR_JSON->playerState.message("actionbar",p.getText());
                        default->{}
                    }
                }
                case BossEventPacket p->{
                    if(p.getAction()==BossEventPacket.Action.CREATE||p.getAction()==BossEventPacket.Action.UPDATE_NAME)
                        playerState.message("bossbar",p.getTitle());
                }
                case SetScorePacket p->{
                    if(p.getAction()==SetScorePacket.Action.SET)for(var entry:p.getInfos())
                        playerState.message("score",entry.getObjectiveId()+" "+Objects.toString(entry.getName(),"")+" "+entry.getScore());
                }
                case UpdateAttributesPacket p->attributes(p);
                case SetHealthPacket p->playerState.put("health",p.getHealth());
                case PlayerHotbarPacket p->{
                    int slot=p.getSelectedHotbarSlot();
                    if(p.isSelectHotbarSlot()&&p.getContainerId()==0&&slot>=0&&slot<9)playerState.put("held",slot);
                }
                case MobEquipmentPacket p->{if(p.getRuntimeEntityId()==entity&&p.getContainerId()==0&&p.getHotbarSlot()>=0&&p.getHotbarSlot()<9)playerState.put("held",p.getHotbarSlot());}
                case NetworkSettingsPacket p->{
                    event("LOGIN Bedrock");
                    session.setCompression(p.getCompressionAlgorithm());session.sendPacketImmediately(login);login=null;
                }
                case PlayStatusPacket p->{
                    event("STATUS "+p.getStatus());
                    if(p.getStatus()==PlayStatusPacket.Status.LOGIN_SUCCESS)send(new ClientCacheStatusPacket());
                    else if(p.getStatus()==PlayStatusPacket.Status.PLAYER_SPAWN){
                        var init=new SetLocalPlayerAsInitializedPacket();init.setRuntimeEntityId(entity);send(init);
                        var end=new ServerboundLoadingScreenPacket();end.setType(ServerboundLoadingScreenPacketType.END_LOADING_SCREEN);send(end);
                        ready();
                    }else fail(p.getStatus().name());
                }
                case ResourcePacksInfoPacket p->{
                    var ids=new ArrayList<String>();
                    for(var pack:p.getResourcePackInfos()){
                        check(pending.add(pack.getPackId()));ids.add(pack.getPackId()+"_"+pack.getPackVersion());
                    }
                    packs(ids.isEmpty()?ResourcePackClientResponsePacket.Status.HAVE_ALL_PACKS:ResourcePackClientResponsePacket.Status.SEND_PACKS,ids);
                }
                case ResourcePackDataInfoPacket p->{
                    check(pending.contains(p.getPackId()));
                    var d=new Download(p);downloads.put(p.getPackId(),d);send(d.next());
                }
                case ResourcePackChunkDataPacket p->{
                    var d=downloads.get(p.getPackId());
                    if(!d.accept(p))send(d.next());
                    else{
                        downloads.remove(p.getPackId());pending.remove(p.getPackId());event("PACK SHA256 OK "+d.length);
                        if(pending.isEmpty())packs(ResourcePackClientResponsePacket.Status.HAVE_ALL_PACKS,List.of());
                    }
                }
                case ResourcePackStackPacket p->{check(pending.isEmpty());packs(ResourcePackClientResponsePacket.Status.COMPLETED,List.of());}
                case StartGamePacket p->{
                    entity=p.getRuntimeEntityId();position=p.getPlayerPosition();tick=p.getCurrentTick();
                    rotation=Vector3f.from(p.getRotation().getX(),p.getRotation().getY(),p.getRotation().getY());
                    coordinates();
                    var radius=new RequestChunkRadiusPacket();radius.setRadius(4);radius.setMaxRadius(4);send(radius);
                    channel.eventLoop().scheduleAtFixedRate(this::heartbeat,50,50,TimeUnit.MILLISECONDS);
                }
                case ItemComponentPacket p->session.getPeer().getCodecHelper().setItemDefinitions(
                    SimpleDefinitionRegistry.<ItemDefinition>builder().addAll(p.getItems()).build());
                case MovePlayerPacket p->{
                    if(p.getRuntimeEntityId()==entity){
                        position=p.getPosition();rotation=p.getRotation();coordinates();
                        if(p.getMode()==MovePlayerPacket.Mode.TELEPORT)teleported=true;
                    }else actorMove(p.getRuntimeEntityId(),p.getPosition());
                }
                case CorrectPlayerMovePredictionPacket p->{position=p.getPosition();coordinates();}
                case ChangeDimensionPacket p->{
                    world.reset();blockIds.clear();window=-1;containerOpen=false;npcId=Long.MIN_VALUE;
                    position=p.getPosition();coordinates();
                    var ack=new PlayerActionPacket();ack.setRuntimeEntityId(entity);ack.setAction(PlayerActionType.DIMENSION_CHANGE_SUCCESS);
                    ack.setBlockPosition(Vector3i.ZERO);ack.setResultPosition(Vector3i.ZERO);send(ack);
                }
                case UpdateBlockPacket p->{if(p.getDataLayer()==0)updateBlock(p.getBlockPosition(),p.getDefinition());}
                case UpdateSubChunkBlocksPacket p->{for(var entry:p.getStandardBlocks())updateBlock(entry.getPosition(),entry.getDefinition());}
                case AddPlayerPacket p->world.spawn(p.getRuntimeEntityId(),p.getUniqueEntityId(),"player",
                    Objects.toString(p.getMetadata().get(EntityDataTypes.NAME),p.getUsername()),p.getPosition().toDouble().sub(0,1.62,0));
                case AddEntityPacket p->world.spawn(p.getRuntimeEntityId(),p.getUniqueEntityId(),Objects.toString(p.getIdentifier(),"unknown"),
                    Objects.toString(p.getMetadata().get(EntityDataTypes.NAME),""),p.getPosition().toDouble());
                case SetEntityDataPacket p->{
                    var name=p.getMetadata().get(EntityDataTypes.NAME);
                    if(name!=null)world.update(p.getRuntimeEntityId(),name.toString(),null);
                }
                case MoveEntityAbsolutePacket p->actorMove(p.getRuntimeEntityId(),p.getPosition());
                case MoveEntityDeltaPacket p->{
                    var actor=world.actors.get(p.getRuntimeEntityId());
                    if(actor!=null){
                        var f=p.getFlags();var prev=actor.pos();
                        world.update(actor.id(),null,Vector3d.from(f.contains(MoveEntityDeltaPacket.Flag.HAS_X)?p.getX():prev.getX(),
                            f.contains(MoveEntityDeltaPacket.Flag.HAS_Y)?p.getY()-(actor.type().equals("player")?1.62:0):prev.getY(),
                            f.contains(MoveEntityDeltaPacket.Flag.HAS_Z)?p.getZ():prev.getZ()));
                    }
                }
                case RemoveEntityPacket p->world.actors.values().removeIf(a->a.unique()==p.getUniqueEntityId());
                case NpcDialoguePacket p->npc(p);
                case NetworkStackLatencyPacket p->{
                    if(p.isFromServer()){var reply=new NetworkStackLatencyPacket();reply.setTimestamp(p.getTimestamp());reply.setFromServer(false);send(reply);}
                }
                case ModalFormRequestPacket p->form(p.getFormId(),p.getFormData());
                case ContainerOpenPacket p->{containerOpen=true;clear();items.clear();window=p.getType()==ContainerType.CONTAINER?Byte.toUnsignedInt(p.getId()):-1;}
                case ContainerClosePacket p->{containerOpen=false;if(Byte.toUnsignedInt(p.getId())==window){clear();window=-1;}}
                case InventoryContentPacket p->{
                    if(p.getContainerId()==0){
                        int i=0;for(var it:p.getContents())inventory(i++,it);
                    }
                    if(window>0&&p.getContainerId()==window){
                        items.clear();int i=0;for(var it:p.getContents())items.put(i++,it);chest();
                    }
                }
                case InventorySlotPacket p->{if(p.getContainerId()==0)inventory(p.getSlot(),p.getItem());else if(window>0&&p.getContainerId()==window){items.put(p.getSlot(),p.getItem());chest();}}
                case ItemStackResponsePacket p->{for(var e:p.getEntries())response(e);}
                case DisconnectPacket p->fail("Bedrock disconnect");
                default->{}
            }
        }catch(Exception e){fail(packet.getClass().getSimpleName()+" "+e.getClass().getSimpleName());}
        return PacketSignal.HANDLED;
    }
    void heartbeatTest(io.netty.channel.embedded.EmbeddedChannel c)throws Exception{
        position=rotation=Vector3f.ZERO;heartbeat();
        c.runPendingTasks();c.checkException();
        var b=c.readOutbound();check(b!=null);io.netty.util.ReferenceCountUtil.release(b);
    }
    void test()throws Exception{
        BedrockCache.test();
        var codec=Bedrock_v2259.CODEC;
        check(codec.getProtocolVersion()==VERSION);
        var helper=codec.createHelper();
        form(41,"{\"type\":\"form\",\"title\":\"星图 · 玩家市场\",\"buttons\":[{\"text\":\"〔1〕返回\"},{\"text\":\"〔4〕分类\"}]}");
        expect("玩家市场");
        var stone=new SimpleItemDefinition("minecraft:stone",1,false);
        helper.setBlockDefinitions(SimpleDefinitionRegistry.<org.cloudburstmc.protocol.bedrock.data.definitions.BlockDefinition>builder()
            .add(new SimpleBlockDefinition("minecraft:air",0,org.cloudburstmc.nbt.NbtMap.EMPTY)).build());
        helper.setItemDefinitions(SimpleDefinitionRegistry.<ItemDefinition>builder().add(stone).build());
        var content=new InventoryContentPacket();content.setContainerId(0);
        var stacks=new ArrayList<>(Collections.nCopies(36,ItemData.AIR));
        stacks.set(0,ItemData.builder().definition(stone).count(3).usingNetId(true).netId(12).build());
        content.setContents(stacks);handlePacket(content);
        var stats=new UpdateAttributesPacket();stats.setRuntimeEntityId(entity);
        stats.getAttributes().add(new AttributeData("minecraft:health",0,20,18));handlePacket(stats);
        var banner=new SetTitlePacket();banner.setType(SetTitlePacket.Type.TITLE);banner.setText("测试");handlePacket(banner);
        position=Vector3f.ZERO;
        for(var packet:List.of(action("select",0,1),action("use",0,1),action("swap",0,1),action("drop",0,1),answer(41,1),answer(41,-1),take(-1,4,11,1))){
            var buf=io.netty.buffer.Unpooled.buffer();
            try{
                codec.tryEncode(helper,buf,packet);
                var copy=codec.tryDecode(helper,buf,codec.getPacketDefinition(packet.getClass()).getId());
                check(copy.getClass()==packet.getClass()&&!buf.isReadable());
                if(copy instanceof ModalFormResponsePacket p)check(p.getFormId()==41&&Objects.equals(p.getFormData(),((ModalFormResponsePacket)packet).getFormData()));
            }finally{buf.release();}
        }
        BedrockAuthManager.create(MinecraftAuth.createHttpClient(),GAME);
        var data="test".getBytes(StandardCharsets.UTF_8);
        var info=new ResourcePackDataInfoPacket();info.setPackId(UUID.randomUUID());info.setChunkCount(1);
        info.setCompressedPackSize(data.length);info.setHash(MessageDigest.getInstance("SHA-256").digest(data));
        var chunk=new ResourcePackChunkDataPacket();chunk.setPackId(info.getPackId());
        chunk.setData(io.netty.buffer.Unpooled.wrappedBuffer(data));
        try{check(new Download(info).accept(chunk));info.setHash(new byte[32]);
            boolean rejected=false;
            try{new Download(info).accept(chunk);}catch(IllegalStateException expected){rejected=true;}
            check(rejected);
        }finally{chunk.release();}
        var signal=signaling();
        try{check(NetherNetChannelFactory.client(signal)!=null);}finally{signal.close();}
        var embedded=new io.netty.channel.embedded.EmbeddedChannel(initializer());
        try{
            embedded.checkException();
            check(session!=null&&session.getCodec().getProtocolVersion()==VERSION);
            player=UUID.randomUUID();
            command("orders");
            heartbeatTest(embedded);
        }finally{closing=true;embedded.finishAndReleaseAll();}
        event("Bedrock "+GAME+" / "+VERSION);
    }
}
