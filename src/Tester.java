import com.google.gson.*;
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
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(failure==null&&!locked&&view==null){
            if(System.nanoTime()>=end)throw new IOException("order timeout");
            wait(200);
        }
        check(failure==null);
        if(!locked)check(view.title().contains("订单")||view.title().contains("调度")||view.entries().values().stream().anyMatch(x->x.contains("委托")||x.contains("调度")||x.contains("订单")));
    }
    synchronized void clear(){view=null;}
    synchronized void expect(String title)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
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
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(failure==null&&(view==null||!view.entries().containsValue(expected))){
            if(System.nanoTime()>=end)throw new IOException("missing button");
            wait(200);
        }
        check(failure==null);
    }
    private boolean isolatedQA;
    static final Set<String> COMMANDS=Set.of("orders","market","ymshop open main","servermenu","starorder bounty normal");
    void step(String line,boolean manual)throws Exception{
        String[] a=line.strip().split(" ",2);
        String arg=a.length>1?a[1].strip():"";
        switch(a[0]){
            case "open"->{check(COMMANDS.contains(arg)||(isolatedQA&&arg.equals("home create")));synchronized(this){clear();locked=false;}command(arg);}
            case "orderResult"->orderResult();
            case "expect"->{check(!arg.isBlank());expect(arg);}
            case "click"->{if(!manual)button(arg);press(arg);}
            case "button"->button(arg);
            case "slot"->{String[] pair=arg.split(" ",2);check(pair.length==2);if(!manual)button(pair[1]);slot(Integer.parseInt(pair[0]),pair[1]);}
            case "back"->{synchronized(this){var v=view;check(v!=null);clear();v.cancel().run();}}
            case "wait"->{int ms=Integer.parseInt(arg);check(ms>=0&&ms<=15000);Thread.sleep(ms);}
            case "list"->{synchronized(this){if(view!=null)event(view.title()+" "+view.entries());}}
            default->throw new IllegalArgumentException("unsupported");
        }
        event("OK "+(Set.of("open","expect","click","button","slot").contains(a[0])?line:a[0]));
    }
    void run(String[] args){
        int code=0;
        boolean live=false;
        try{
            if(args.length==0){System.out.println("selftest | connect HOST PORT [script.txt]"+(getClass().getSimpleName().equals("JavaTester")?" | local PORT [script.txt]":""));return;}
            if(args[0].equals("selftest")){
                test();int[] out={-1};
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
            var steps=manual?List.<String>of():Files.readAllLines(Path.of(args[i+1]));
            isolatedQA=(local&&port==25975&&getClass().getSimpleName().equals("JavaTester"))||("127.0.0.1".equals(host)&&port==25976&&getClass().getSimpleName().equals("BedrockTester"));live=true;connect(host,port,local);
            check(joined.await(120,TimeUnit.SECONDS)&&failure==null);
            if(manual){
                System.out.println("open orders | open market | open ymshop open main | list | click 完整名称 | back | quit");
                var input=new BufferedReader(System.console()==null?new InputStreamReader(System.in):System.console().reader());
                for(String s;failure==null&&(s=input.readLine())!=null&&!s.equals("quit");){
                    try{step(s,true);}catch(Exception e){event("操作未完成，请检查当前页面和按钮名称");}
                }
                check(failure==null);
            }else{
                int k=0;
                for(String raw:steps){
                    String s=raw.replace("\ufeff","").strip();if(s.isEmpty()||s.startsWith("#"))continue;
                    event("STEP "+(++k));check(failure==null);step(s,false);
                }
                check(k>0&&failure==null);event("PASS script");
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

