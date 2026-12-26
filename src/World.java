import java.util.*;
import java.util.concurrent.TimeUnit;
import org.cloudburstmc.math.vector.Vector3d;
import org.cloudburstmc.math.vector.Vector3i;

// All accesses run under the tester monitor. Timed waits release it for packet callbacks.
final class World {
    static final List<String> FACES=List.of("down","up","north","south","west","east");
    static final Vector3i[] NORMAL={Vector3i.from(0,-1,0),Vector3i.UNIT_Y,Vector3i.from(0,0,-1),
        Vector3i.UNIT_Z,Vector3i.from(-1,0,0),Vector3i.UNIT_X};
    static final Set<String> OPS=Set.of("move","look","jump","sneak","expect_position","use_block","place_block",
        "break_block","expect_block_update","entities","expect_entity","interact","talk","expect_dialogue","choose","advance");
    static double num(String s,double limit){
        double n=Double.parseDouble(s);
        Scenario.require(Math.abs(n)<=limit,"坐标或角度超出范围");
        return n;
    }
    static Vector3i block(String[] a){
        int x=Integer.parseInt(a[0]),y=Integer.parseInt(a[1]),z=Integer.parseInt(a[2]);
        Scenario.require(Math.abs((long)x)<=30000000&&Math.abs((long)z)<=30000000&&Math.abs((long)y)<=4096,"方块越界");
        return Vector3i.from(x,y,z);
    }
    static void validate(String op,String arg,String[] a){
        switch(op){
            case "move"->{
                Scenario.require(a.length==2,"move dx dz");
                double length=Math.hypot(num(a[0],32),num(a[1],32));
                Scenario.require(length>=.01&&length<=32,"每次移动 0.01 到 32 格");
            }
            case "look"->{Scenario.require(a.length==2,"look yaw pitch");num(a[0],360);num(a[1],90);}
            case "expect_position"->{
                Scenario.require(a.length==4,"expect_position x y z 容差");
                for(int i=0;i<3;i++)num(a[i],30000000);
                Scenario.require(num(a[3],32)>=0,"容差不能为负");
            }
            case "jump","entities","advance"->Scenario.require(arg.isBlank(),"不接受参数");
            case "sneak"->Scenario.require(Set.of("on","off").contains(arg),"sneak on/off");
            case "expect_entity","interact","talk","expect_dialogue","choose"->Scenario.require(!arg.isBlank(),"缺少目标或文字");
            case "expect_block_update"->{
                Scenario.require(a.length==3||a.length==4,"expect_block_update x y z [协议状态ID]");
                block(a);if(a.length==4)Scenario.number(a[3],Integer.MAX_VALUE);
            }
            case "use_block","place_block","break_block"->{
                boolean dig=op.equals("break_block");
                Scenario.require(a.length==(dig?5:4)&&FACES.contains(a[3]),"x y z 方位，挖掘还需持续毫秒数");
                block(a);
                if(dig)Scenario.require(Scenario.number(a[4],15000)>=50,"至少 50ms");
            }
            default->throw new IllegalArgumentException("未知步骤 "+op);
        }
    }

    record Actor(long id,long unique,String type,String name,Vector3d pos){
        boolean matches(String target){
            if(target.startsWith("id:"))return target.equals("id:"+id);
            if(target.startsWith("type:"))return type.equals(target.substring(5).replaceFirst("^minecraft:",""));
            return !name.isBlank()&&name.equals(target);
        }
    }
    final Tester owner;
    final PlayerState state;
    final Map<Long,Actor> actors=new LinkedHashMap<>();
    final Map<Vector3i,Integer> changes=new LinkedHashMap<>();
    Vector3d pos;
    float yaw,pitch;
    boolean sneak;
    long revision;
    World(Tester t){owner=t;state=t.playerState;}
    void reset(){
        actors.clear();changes.clear();pos=null;sneak=false;revision++;
        state.values.keySet().removeAll(Set.of("x","y","z","yaw","pitch"));
        owner.clear();state.messages.clear();owner.notifyAll();
    }
    void correct(Vector3d point,float yaw,float pitch){
        revision++;
        this.yaw=yaw;this.pitch=pitch;set(point);
    }
    void set(Vector3d p){
        pos=p;
        state.position(p.getX(),p.getY(),p.getZ());
        state.put("yaw",yaw);state.put("pitch",pitch);
    }
    void spawn(long id,long unique,String type,String name,Vector3d p){
        if(!actors.containsKey(id)&&actors.size()>=4096)actors.remove(actors.keySet().iterator().next());
        actors.put(id,new Actor(id,unique,type.replaceFirst("^minecraft:",""),Tester.clean(name),p));
        owner.notifyAll();
    }
    void update(long id,String name,Vector3d p){
        var old=actors.get(id);
        if(old!=null)spawn(id,old.unique,old.type,name==null?old.name:name,p==null?old.pos:p);
    }
    void changed(Vector3i p,int id){
        changes.remove(p);
        if(changes.size()>=4096)changes.remove(changes.keySet().iterator().next());
        changes.put(p,id);owner.notifyAll();
    }
    List<Actor> nearby(String target,double range){
        return actors.values().stream().filter(e->pos!=null&&e.pos.distance(pos)<=range+1e-5&&(target==null||e.matches(target))).toList();
    }
    void pause(int ms,long start)throws Exception{
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(ms);
        while(owner.failure==null&&revision==start){
            long left=end-System.nanoTime();if(left<=0)return;
            TimeUnit.NANOSECONDS.timedWait(owner,left);
        }
        throw new IllegalStateException(owner.failure==null?"服务器修正位置，当前动作已停止":owner.failure);
    }
    void face(Vector3d to){
        var d=to.sub(pos.add(0,sneak?1.27:1.62,0));
        yaw=(float)Math.toDegrees(Math.atan2(-d.getX(),d.getZ()));
        pitch=(float)-Math.toDegrees(Math.atan2(d.getY(),Math.hypot(d.getX(),d.getZ())));
    }
    void frame(Vector3d point,boolean forward,boolean jumping,boolean ground)throws Exception{
        long start=revision;
        Scenario.require(!owner.hasView(),"请先关闭菜单");
        var delta=point.sub(pos);
        set(point);
        owner.motion(delta,forward,jumping,ground);
        pause(50,start);
    }
    void still()throws Exception{frame(pos,false,false,true);}
    void execute(String op,String arg)throws Exception{
        String[] a=arg.split("\\s+");
        switch(op){
            case "expect_position"->{
                var target=Vector3d.from(num(a[0],3e7),num(a[1],3e7),num(a[2],3e7));
                state.await(()->pos!=null&&pos.distance(target)<=Double.parseDouble(a[3]),()->String.valueOf(pos));return;
            }
            case "expect_block_update"->{
                var key=block(a);
                state.await(()->changes.containsKey(key)&&(a.length==3||changes.get(key)==Integer.parseInt(a[3])),()->"state="+changes.get(key));
                owner.event("BLOCK "+key+" "+changes.remove(key));return;
            }
            case "expect_dialogue"->{
                state.await(()->state.consume("dialogue",arg)||state.consume("chat",arg)||state.consume("title",arg)
                    ||state.consume("subtitle",arg)||state.consume("actionbar",arg),()->"对话未匹配");return;
            }
            case "choose"->{owner.button(arg);state.messages.clear();owner.press(arg);return;}
            case "entities"->{for(var e:nearby(null,32))owner.event("ENTITY "+e);return;}
            case "expect_entity"->{state.await(()->!nearby(arg,32).isEmpty(),()->"32 格内无匹配实体");return;}
        }
        Scenario.require(pos!=null&&!owner.hasView(),"等待出生并关闭菜单后再操作");
        var origin=pos;
        switch(op){
            case "move"->{
                double dx=Double.parseDouble(a[0]),dz=Double.parseDouble(a[1]);
                int ticks=(int)Math.ceil(Math.hypot(dx,dz)/(sneak?.05:.16));
                yaw=(float)Math.toDegrees(Math.atan2(-dx,dz));
                try{
                    for(int i=1;i<=ticks;i++)frame(origin.add(dx*i/ticks,0,dz*i/ticks),true,false,true);
                    still();
                }catch(Exception stop){
                    // Release forward input without overriding a server correction.
                    if(owner.failure==null)owner.stopMoving();
                    throw stop;
                }
            }
            case "look"->{yaw=Float.parseFloat(a[0]);pitch=Float.parseFloat(a[1]);still();}
            case "jump"->{
                double h=0,v=.42;
                do{
                    h+=v;frame(origin.add(0,Math.max(0,h),0),false,v==.42,h<=0);
                    v=(v-.08)*.98;
                }while(h>0);
            }
            case "sneak"->{sneak=arg.equals("on");still();}
            case "advance"->{
                Scenario.require(!sneak,"请先关闭潜行");
                state.messages.clear();sneak=true;
                try{still();}finally{
                    sneak=false;
                    if(pos!=null&&owner.failure==null)owner.motion(Vector3d.ZERO,false,false,true);
                }
            }
            case "talk","interact"->{
                state.await(()->!nearby(arg,3).isEmpty(),()->"3 格内无匹配实体");
                Scenario.require(pos!=null&&!owner.hasView(),"目标搜索期间场景已变化");
                var matches=nearby(arg,3);
                Scenario.require(matches.size()==1,"同名目标，请使用 id:编号");
                var e=matches.getFirst();
                face(e.pos.add(0,1,0));still();
                var current=nearby(arg,3);
                Scenario.require(!owner.hasView()&&current.size()==1&&current.getFirst().id==e.id&&current.getFirst().unique==e.unique,"目标已变化");
                if(op.equals("talk"))state.messages.clear();
                owner.interact(e.id);
            }
            case "use_block","place_block","break_block"->{
                var key=block(a);
                int side=FACES.indexOf(a[3]);
                var hit=NORMAL[side].toDouble().mul(.5).add(.5,.5,.5);
                var aim=key.toDouble().add(hit);
                Scenario.require(aim.distance(pos.add(0,sneak?1.27:1.62,0))<=4.5,"方块超出交互范围");
                face(aim);still();
                Scenario.require(!owner.hasView(),"菜单已打开");
                if(op.equals("place_block")){
                    var held=state.values.get("held");
                    Scenario.require(held!=null&&state.bag[held.intValue()]!=null,"先选中非空快捷格");
                }
                changes.remove(key);
                if(op.equals("place_block"))changes.remove(key.add(NORMAL[side]));
                if(!op.equals("break_block"))owner.blockAction("use",key,side,hit);
                else{
                    long start=revision;
                    owner.blockAction("start",key,side,hit);
                    try{
                        pause(Integer.parseInt(a[4]),start);
                        Scenario.require(!owner.hasView(),"挖掘被菜单中断");
                        owner.blockAction("finish",key,side,hit);
                    }catch(Exception interrupted){
                        if(revision==start&&owner.failure==null)owner.blockAction("cancel",key,side,hit);
                        throw interrupted;
                    }
                }
            }
            default->throw new IllegalArgumentException(op);
        }
    }
}
