import org.cloudburstmc.math.vector.*;

// Invoked only with the offline test doubles compiled by offline.ps1.
final class WorldChecks {
    static void reject(Tester t,String line,String reason)throws Exception{
        try{t.step(line,false);throw new AssertionError("Unexpected success "+line);}
        catch(IllegalArgumentException|IllegalStateException e){
            if(!e.getMessage().contains(reason))throw e;
        }
    }
    public static void main(String[] args)throws Exception{
        Tester t=(Tester)Class.forName(args[0]).getDeclaredConstructor().newInstance();
        t.connect("mock",1,false);
        var w=t.world;
        t.step("timeout 20",false);
        reject(t,"move NaN 2","超出范围");
        reject(t,"move 33 0","超出范围");
        reject(t,"look 0 -91","超出范围");
        reject(t,"break_block 1 64 1 up 0","至少");
        reject(t,"use_block 200 64 1 up","范围");
        reject(t,"expect_block_update 1 64 1","超时");
        synchronized(t){
            w.spawn(43,999,"villager","守卫",Vector3d.from(1,64,1));
            w.changed(Vector3i.from(1,64,1),7);
        }
        reject(t,"talk 守卫","同名");
        t.step("expect_block_update 1 64 1 7",false);
        reject(t,"expect_block_update 1 64 1","超时");
        synchronized(t){
            w.actors.remove(43L);
            w.update(42,null,Vector3d.from(16,64,0));
        }
        reject(t,"interact id:42","超时");
        synchronized(t){
            var correction=Thread.startVirtualThread(()->{
                synchronized(t){w.correct(Vector3d.from(2,64,1),45,0);}
            });
            reject(t,"move 2 0","修正");
            Tester.check(w.pos.equals(Vector3d.from(2,64,1)));
            w.reset();
        }
        reject(t,"expect_entity 守卫","超时");
        reject(t,"jump","出生");
        System.out.println("PASS world guards "+t.platform());
    }
}
