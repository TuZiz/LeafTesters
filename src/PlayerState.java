import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

// All updates and reads use the owning tester's monitor, including packet callbacks.
final class PlayerState {
    record Item(String id,int count,String name){
        boolean matches(String key){
            if(key.startsWith("name:"))return name.equals(key.substring(5));
            String idKey=key.toLowerCase(Locale.ROOT);
            return id.equals(idKey.contains(":")?idKey:"minecraft:"+idKey);
        }
    }
    record Message(String channel,String text){}
    record Baseline(String metric,double value){}
    final Tester owner;
    final Map<String,Double> values=new TreeMap<>();
    final Item[] bag=new Item[36];
    final BitSet known=new BitSet(36);
    final Map<String,Baseline> saved=new HashMap<>();
    final ArrayDeque<Message> messages=new ArrayDeque<>();
    int timeout=15000;
    PlayerState(Tester owner){this.owner=owner;}
    void put(String key,double value){
        if(Double.isFinite(value))values.put(key,value);
        owner.notifyAll();
    }
    void position(double x,double y,double z){put("x",x);put("y",y);put("z",z);}
    void slot(int i,Item stack){
        if(i<0||i>=36)return;
        bag[i]=stack;known.set(i);owner.notifyAll();
    }
    void message(String channel,String raw){
        if(raw==null)return;
        String text=Tester.clean(raw);
        if(text.isBlank())return;
        if(messages.size()==256)messages.removeFirst();
        messages.addLast(new Message(channel,text));
        owner.notifyAll();
    }
    boolean consume(String channel,String text){
        var it=messages.iterator();
        while(it.hasNext()){
            var m=it.next();
            if((channel.equals("any")||m.channel.equals(channel))&&m.text.contains(text)){
                it.remove();return true;
            }
        }
        return false;
    }
    Double read(String key){
        if(!key.startsWith("item:")&&!key.equals("free"))return values.get(key);
        if(known.cardinality()!=36)return null;
        double n=0;
        for(Item item:bag){
            if(key.equals("free")){if(item==null)n++;}
            else if(item!=null&&item.matches(key.substring(5)))n+=item.count;
        }
        return n;
    }
    static boolean compare(double x,String op,double y){
        return switch(op){
            case "=="->x==y; case "!="->x!=y; case ">="->x>=y; case "<="->x<=y;
            case ">"->x>y; case "<"->x<y; default->throw new IllegalArgumentException(op);
        };
    }
    void await(BooleanSupplier condition,java.util.function.Supplier<String> actual)throws Exception{
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeout);
        while(owner.failure==null){
            if(condition.getAsBoolean())return;
            long remaining=end-System.nanoTime();
            if(remaining<=0)throw new IllegalStateException("超时 "+timeout+"ms 实际值 "+actual.get());
            TimeUnit.NANOSECONDS.timedWait(owner,remaining);
        }
        throw new IllegalStateException(owner.failure);
    }
    String describe(int i){return !known.get(i)?"unknown":bag[i]==null?"empty":bag[i].toString();}
    void execute(String op,String arg)throws Exception{
        String[] a=arg.split("\\s+");
        switch(op){
            case "timeout"->timeout=Integer.parseInt(arg);
            case "state"->owner.event("STATE "+values+" free="+read("free"));
            case "inventory"->{
                var result=new TreeMap<Integer,String>();
                for(int i=0;i<36;i++)if(bag[i]!=null)result.put(i,describe(i));
                owner.event("INVENTORY known="+known.cardinality()+" "+result);
            }
            case "clear_messages"->messages.clear();
            case "expect_message"->{
                String text=arg.split("\\s+",2)[1];
                await(()->consume(a[0],text),()->"未匹配 "+a[0]+"，缓冲 "+messages.size()+" 条");
            }
            case "expect_slot"->{
                int i=Integer.parseInt(a[0]);
                await(()->known.get(i)&&(bag[i]==null?a[1].equals("empty"):bag[i].matches(a[1])),()->describe(i));
            }
            case "save"->{
                await(()->read(a[1])!=null,()->"unknown");
                saved.put(a[0],new Baseline(a[1],read(a[1])));
                owner.event("BASE "+a[0]+"="+read(a[1]));
            }
            case "assert","expect_item","delta"->{
                Baseline base=op.equals("delta")?saved.get(a[0]):new Baseline(op.equals("expect_item")?"item:"+a[0]:a[0],0);
                Scenario.require(base!=null,"未保存 "+a[0]);
                double target=Double.parseDouble(a[2]);
                java.util.function.Supplier<Double> value=()->{
                    Double now=read(base.metric);
                    return now==null?null:now-base.value;
                };
                await(()->value.get()!=null&&compare(value.get(),a[1],target),()->Objects.toString(value.get(),"unknown"));
                owner.event("ACTUAL "+value.get());
            }
            case "select","use","drop","swap"->{
                Scenario.require(!owner.hasView(),"请先关闭菜单");
                if(op.equals("swap")){
                    int from=Integer.parseInt(a[0]),to=Integer.parseInt(a[1]);
                    await(()->known.get(from)&&known.get(to),()->"unknown");
                    Item src=bag[from],dst=bag[to];
                    Scenario.require(src!=null&&!src.equals(dst),"源格为空或物品不可区分");
                    Scenario.require(!owner.hasView(),"菜单已打开");
                    owner.operate(op,from,to);
                    await(()->!owner.pendingAction()&&Objects.equals(bag[from],dst)&&src.equals(bag[to]),()->describe(from)+" / "+describe(to));
                }else{
                    if(!op.equals("select"))Scenario.require(values.containsKey("held"),"请先 select 快捷格");
                    int i=op.equals("select")?Integer.parseInt(arg):values.get("held").intValue();
                    await(()->known.get(i),()->"unknown");
                    Item prev=bag[i];
                    Scenario.require(op.equals("select")||prev!=null,"手持格为空");
                    Scenario.require(!owner.hasView(),"菜单已打开");
                    Scenario.require(op.equals("select")||values.get("held").intValue()==i,"手持格已变化");
                    owner.operate(op,i,0);
                    if(op.equals("select"))put("held",i);
                    if(op.equals("drop"))await(()->!owner.pendingAction()&&(prev.count==1?bag[i]==null:
                        bag[i]!=null&&bag[i].id.equals(prev.id)&&bag[i].count==prev.count-1),()->describe(i));
                }
            }
            default->throw new IllegalArgumentException(op);
        }
    }
}
