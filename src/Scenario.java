import java.nio.file.*;
import java.util.*;
import org.geysermc.geyser.platform.spigot.shaded.org.yaml.snakeyaml.*;
import org.geysermc.geyser.platform.spigot.shaded.org.yaml.snakeyaml.constructor.SafeConstructor;

// Both input formats compile to the same steps before any connection is made.
final class Scenario {
    record Step(int index,String text){}
    static void require(boolean ok,String why){
        if(!ok)throw new IllegalArgumentException(why);
    }
    static List<Step> read(Path file,String client,boolean qa)throws Exception{
        String text=Files.readString(file).replace("\ufeff","");
        List<Step> result=new ArrayList<>();
        int n=0;
        if(file.toString().toLowerCase(Locale.ROOT).matches(".*\\.ya?ml")){
            var options=new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            options.setMaxAliasesForCollections(0);
            Object root=new Yaml(new SafeConstructor(options)).load(text);
            require(root instanceof Map,"YAML 需要 steps");
            var doc=(Map<?,?>)root;
            require(Set.of("client","name","steps").containsAll(doc.keySet()),"未知 YAML 字段");
            Object target=doc.get("client");
            require(!doc.containsKey("client")||client.equals(target)||"both".equals(target),"client 与测试器不匹配");
            require(doc.get("steps") instanceof List,"steps 必须是列表");
            for(Object raw:(List<?>)doc.get("steps")){
                n++;
                if(raw instanceof Map<?,?> m&&m.size()==1){
                    var e=m.entrySet().iterator().next();
                    require(e.getKey() instanceof String key&&key.matches("[a-zA-Z_]+")&&
                        (e.getValue()==null||e.getValue() instanceof String||e.getValue() instanceof Number),"无效步骤 "+n);
                    raw=e.getKey()+(e.getValue()==null?"":" "+e.getValue());
                }
                require(raw instanceof String,"无效步骤 "+n);
                result.add(new Step(n,((String)raw).strip()));
            }
        }else{
            for(String line:text.lines().toList()){
                n++;
                String s=line.strip();
                if(!s.isEmpty()&&!s.startsWith("#"))result.add(new Step(n,s));
            }
        }
        require(!result.isEmpty(),"空脚本");
        for(var s:result){
            try{validate(s.text(),qa);}
            catch(IllegalArgumentException ex){throw new IllegalArgumentException("步骤/行 "+s.index()+" "+ex.getMessage());}
        }
        return result;
    }
    static final Set<String> channels=Set.of("dialogue","chat","actionbar","title","subtitle","bossbar","score","any");
    static final Set<String> stats=Set.of("health","food","saturation","level","xp","x","y","z","yaw","pitch","held","free");
    static final String ops="(?:==|!=|>=|<=|>|<)";
    static int number(String s,int max){
        int i=Integer.parseInt(s);
        require(i>=0&&i<=max,"超出范围 0.."+max);
        return i;
    }
    static void validate(String line,boolean qa){
        String[] a=line.strip().split("\\s+",2);
        String v=a.length==2?a[1].strip():"";
        String[] args=v.split("\\s+");
        require(!line.contains("\n")&&!line.contains("\r"),"步骤不能跨行");
        switch(a[0]){
            case "open"->require(Tester.COMMANDS.contains(v)||(qa&&Set.of("home create","home tp").contains(v)),"入口不可用");
            case "wait"->number(v,15000);
            case "timeout"->require(number(v,120000)>0,"超时必须大于零");
            case "expect","click","button"->require(!v.isBlank(),"缺少名称");
            case "slot"->require(v.matches("\\d+ .+"),"slot 序号 名称");
            case "orderResult","list","back","state","inventory","clear_messages","use","drop"->require(v.isEmpty(),"不接受参数");
            case "select"->number(v,8);
            case "swap"->{
                require(args.length==2,"swap 背包格 快捷格");
                require(number(args[0],35)!=number(args[1],8),"不能交换同一格");
            }
            case "expect_message"->require(args.length>=2&&channels.contains(args[0]),"expect_message 频道 文字");
            case "expect_slot"->{
                require(args.length==2,"expect_slot 序号 物品ID或empty");
                number(args[0],35);
            }
            case "expect_item","assert","save","delta"->{
                if(a[0].equals("save")){
                    require(args.length==2&&args[0].matches("\\w+"),"save 变量 指标");
                }else{
                    require(args.length==3&&args[1].matches(ops)&&Double.isFinite(Double.parseDouble(args[2])),"指标 比较符 数值");
                }
                String metric=a[0].equals("save")?args[1]:args[0];
                if(a[0].equals("delta"))require(metric.matches("\\w+"),"无效变量名");
                else if(!a[0].equals("expect_item"))require(stats.contains(metric)||metric.matches("item:.+"),"未知指标 "+metric);
            }
            default->World.validate(a[0],v,args);
        }
    }
}
