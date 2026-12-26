import com.google.gson.*;
import org.cloudburstmc.math.vector.Vector3d;
import org.cloudburstmc.math.vector.Vector3i;
import java.util.*;
import java.nio.file.*;
import java.time.*;
import java.util.concurrent.*;
import java.net.*;
import java.io.*;
import net.raphimc.minecraftauth.msa.model.MsaDeviceCode;

abstract class Tester implements AutoCloseable {
    final CountDownLatch joined=new CountDownLatch(1);
    volatile String failure;
    final PlayerState playerState=new PlayerState(this);
    final World world=new World(this);
    void stopMoving(){}
    abstract void motion(Vector3d delta,boolean forward,boolean jumping,boolean ground);
    abstract void blockAction(String action,Vector3i pos,int side,Vector3d hit);
    abstract void interact(long id);
    abstract void operate(String action,int slot,int target);
    boolean pendingAction(){return false;}
    boolean hasView(){return view!=null;}
    String platform(){return getClass().getSimpleName().startsWith("Java")?"java":"bedrock";}
    record View(String title,Map<Integer,String> entries,java.util.function.IntConsumer press,Runnable cancel){}
    private View view;
    final List<String> log=new CopyOnWriteArrayList<>();
    abstract void connect(String host,int port,boolean local)throws Exception;
    abstract void command(String cmd);
    abstract void test()throws Exception;
    public abstract void close();
    static void authorize(MsaDeviceCode code){
        if(System.console()==null)throw new IllegalStateException("interactive console required");
        System.console().printf("仅在本人设备完成 Microsoft 授权 %s  %s%n",code.getVerificationUri(),code.getUserCode());
    }
    static void check(boolean ok){if(!ok)throw new IllegalStateException("check failed");}
    static String clean(String s){return s.replaceAll("§.|[\\p{Co}\\p{Cf}\\p{Cc}]","").replaceFirst("^〔\\d+〕","").strip();}
    synchronized void event(String s){log.add(s);System.out.println(s);}
    synchronized void fail(String msg){if(failure==null){failure=msg;event("FAIL "+msg);}joined.countDown();notifyAll();}
    void ready(){if(joined.getCount()>0){event("READY");joined.countDown();}}
    synchronized void show(String title,Map<Integer,String> entries,java.util.function.IntConsumer press,Runnable cancel){
        var items=new TreeMap<Integer,String>();entries.forEach((k,v)->items.put(k,clean(v)));
        view=new View(clean(title),Map.copyOf(items),press,cancel);
        playerState.message("dialogue",title);
        event("VIEW "+view.title()+" "+items);
        var seen=new HashSet<String>();
        for(String s:items.values()){
            if(s.isBlank()||s.contains("�")||s.contains("ce:layout/"))event("WARN 检查空白或布局编码");
            if(!s.isBlank()&&!seen.add(s))event("WARN 同名选项 "+s);
        }
        notifyAll();
    }
    boolean locked;
    synchronized void notice(String msg){
        if(msg==null)return;
        playerState.message("chat",msg);
        if(msg.contains("supply-head")||msg.contains("supply-stone")||msg.contains("supply-wood")||msg.contains("supply-core")){
            fail("订单显示未翻译的供货条件");return;
        }
        if(msg.contains("请先加入空岛")||msg.contains("入驻条件")){
            locked=true;event(msg.contains("请先加入空岛")?"LOCKED 需要空岛或订单权限":"LOCKED 未满足入驻条件");notifyAll();return;
        }
        if(msg.contains("尚未取得供货资格")||msg.contains("星港供货资格")){
            locked=true;event("LOCKED 供货资格不足，未进入订单页");notifyAll();
        }
    }
    synchronized void orderResult()throws Exception{
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(playerState.timeout);
        while(failure==null&&!locked&&view==null){
            if(System.nanoTime()>=end)throw new IOException("order timeout");
            wait(200);
        }
        check(failure==null);
        if(!locked)check(view.title().contains("订单")||view.title().contains("调度")||view.entries().values().stream().anyMatch(x->x.contains("委托")||x.contains("调度")||x.contains("订单")));
    }
    synchronized void clear(){view=null;}
    synchronized void expect(String title)throws Exception{
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(playerState.timeout);
        while(failure==null&&(view==null||!view.title().contains(title))){
            if(System.nanoTime()>=end)throw new IOException("timeout");
            wait(200);
        }
        check(failure==null);
    }
    synchronized void press(String name){
        check(view!=null&&!name.isBlank());
        var v=view;
        var matches=v.entries().entrySet().stream().filter(e->e.getValue().equals(name)).toList();
        check(matches.size()==1);
        clear();v.press().accept(matches.getFirst().getKey());
    }
    synchronized void slot(int slot,String expected){
        var v=view;
        check(v!=null&&!expected.isBlank()&&expected.equals(v.entries().get(slot)));
        clear();v.press().accept(slot);
    }
    synchronized void button(String expected)throws Exception{
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(playerState.timeout);
        while(failure==null&&(view==null||!view.entries().containsValue(expected))){
            if(System.nanoTime()>=end)throw new IOException("missing button");
            wait(200);
        }
        check(failure==null);
    }
    private boolean isolatedQA;
    static final Set<String> COMMANDS=Set.of("orders","market","ymshop open main","servermenu","starorder bounty normal");
    void step(String line,boolean manual)throws Exception{
        Scenario.validate(line,isolatedQA);
        String[] a=line.strip().split("\\s+",2);
        String arg=a.length>1?a[1].strip():"";
        switch(a[0]){
            case "open"->{synchronized(this){clear();locked=false;}command(arg);}
            case "orderResult"->orderResult();
            case "expect"->{check(!arg.isBlank());expect(arg);}
            case "click"->{if(!manual)button(arg);press(arg);}
            case "button"->button(arg);
            case "slot"->{String[] pair=arg.split(" ",2);check(pair.length==2);if(!manual)button(pair[1]);slot(Integer.parseInt(pair[0]),pair[1]);}
            case "back"->{synchronized(this){var v=view;check(v!=null);clear();v.cancel().run();}}
            case "wait"->{int ms=Integer.parseInt(arg);check(ms>=0&&ms<=15000);Thread.sleep(ms);}
            case "list"->{synchronized(this){if(view!=null)event(view.title()+" "+view.entries());}}
            default->{synchronized(this){
                if(World.OPS.contains(a[0]))world.execute(a[0],arg);
                else playerState.execute(a[0],arg);
            }}
        }
        event("OK "+line);
    }
    void scenarioTest()throws Exception{
        step("assert health >= 10",false);
        step("expect_item stone == 3",false);
        step("expect_slot 0 minecraft:stone",false);
        step("expect_message title 测试",false);
        step("save before item:stone",false);
        synchronized(this){playerState.slot(0,null);}
        step("delta before == -3",false);
        step("timeout 5",false);
        for(String bad:List.of("expect_message title 测试","assert health < 0","expect_slot 0 stone")){
            try{step(bad,false);throw new AssertionError(bad);}
            catch(IllegalStateException expected){check(expected.getMessage().startsWith("超时"));}
        }
        step("timeout 15000",false);
        event("PASS scenario "+platform());
    }
    void run(String[] args){
        int code=0;
        boolean live=false;
        try{
            if(args.length==0){System.out.println("selftest | lint FILE... | connect HOST PORT [script.txt]"+(getClass().getSimpleName().equals("JavaTester")?" | local PORT [script.txt]":""));return;}
            if(args[0].equals("lint")){
                check(args.length>1);
                for(int j=1;j<args.length;j++){
                    Path file=Path.of(args[j]);
                    event("PASS lint "+file.getFileName()+" "+Scenario.read(file,platform(),true).size());
                }
                return;
            }
            if(args[0].equals("selftest")){
                test();scenarioTest();int[] out={-1};
                show("测试",Map.of(2,"同名",4,"同名",6,"〔7〕返回"),i->out[0]=i,()->{});
                try{press("同名");}catch(IllegalStateException expected){}
                check(out[0]==-1);press("返回");check(out[0]==6&&view==null);
                int[] selected={-1};
                show("商店",Map.of(0,"材料",1,"材料"),n->selected[0]=n,()->{});
                try{slot(0,"返回");}catch(IllegalStateException expected){}
                check(selected[0]==-1);step("slot 1 材料",false);check(selected[0]==1);
                notice("工业订单 · 尚未取得供货资格");check(locked);event("PASS offline");return;
            }
            boolean local=args[0].equals("local");int i=local?1:2;
            check((local||args[0].equals("connect"))&&(args.length==i+1||args.length==i+2));
            int port=Integer.parseInt(args[i]);check(port>0&&port<65536);
            String host=local?"127.0.0.1":args[1];
            boolean manual=args.length==i+1;
            isolatedQA=(local&&port==25975&&getClass().getSimpleName().equals("JavaTester"))||("127.0.0.1".equals(host)&&port==25976&&getClass().getSimpleName().equals("BedrockTester"));
            var steps=manual?List.<Scenario.Step>of():Scenario.read(Path.of(args[i+1]),platform(),isolatedQA);
            live=true;connect(host,port,local);
            check(joined.await(120,TimeUnit.SECONDS)&&failure==null);
            if(manual){
                System.out.println("open orders | open market | open ymshop open main | list | click 完整名称 | back | state | inventory | select 0 | use | move 0 1 | entities | talk 名称 | quit");
                var input=new BufferedReader(System.console()==null?new InputStreamReader(System.in):System.console().reader());
                for(String s;failure==null&&(s=input.readLine())!=null&&!s.equals("quit");){
                    try{step(s,true);}catch(Exception e){event("操作未完成，请检查语法、状态和菜单");}
                }
                check(failure==null);
            }else{
                for(var step:steps){
                    event("STEP "+step.index()+" "+step.text());
                    check(failure==null);
                    try{step(step.text(),false);}
                    catch(IllegalArgumentException|IllegalStateException|IOException e){
                        event("FAILED "+step.index()+" "+e.getMessage());throw e;
                    }
                }
                check(failure==null);event("PASS script");
            }
        }catch(Throwable t){
            code=1;System.err.println("FAIL "+t.getClass().getSimpleName());
            if(!live)t.printStackTrace();
            else {
                for(Throwable e=t;e!=null;e=e.getCause()){
                    var frame=e.getStackTrace().length==0?"":e.getStackTrace()[0].toString();
                    event("FAIL "+e.getClass().getSimpleName()+" "+frame);
                    if(e==e.getCause())break;
                }
            }
        }finally{
            if(live){
                try{close();Files.writeString(Path.of(getClass().getSimpleName()+"-"+System.currentTimeMillis()+".json"),new Gson().toJson(log),StandardOpenOption.CREATE_NEW);}
                catch(Exception e){System.err.println("关闭或写报告失败");code=1;}
            }
            System.exit(code);
        }
    }
}
