import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.io.IOException;
import com.google.gson.JsonParser;
import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;

final class BedrockCache {
    private static final int FLAGS=WinCrypt.CRYPTPROTECT_UI_FORBIDDEN;
    private static final byte[] SCOPE="LeafTesters/Bedrock/qa/v1".getBytes(StandardCharsets.UTF_8);
    static Path file(){
        Path root=Path.of(System.getenv("LOCALAPPDATA"));
        if(!root.isAbsolute()) throw new IllegalStateException();
        return root.resolve("LeafTesters/Bedrock/qa-v1.dpapi");
    }
    static byte[] protect(byte[] data){
        return Crypt32Util.cryptProtectData(data,SCOPE,FLAGS,"LeafTesters QA",null);
    }
    static byte[] recover(byte[] data){
        return Crypt32Util.cryptUnprotectData(data,SCOPE,FLAGS,null);
    }
    static BedrockAuthManager load(String game)throws IOException{
        Path path=file();
        if(Files.notExists(path)) return null;
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>2097152) throw new IOException();
        byte[] data=recover(Files.readAllBytes(path));
        try{
            var obj=JsonParser.parseString(new String(data,StandardCharsets.UTF_8)).getAsJsonObject();
            return BedrockAuthManager.fromJson(MinecraftAuth.createHttpClient(),game,obj);
        }finally{Arrays.fill(data,(byte)0);}
    }
    static void save(BedrockAuthManager manager)throws IOException{
        byte[] data=BedrockAuthManager.toJson(manager).toString().getBytes(StandardCharsets.UTF_8);
        byte[] encrypted;
        try{encrypted=protect(data);}finally{Arrays.fill(data,(byte)0);}
        Path path=file();
        Files.createDirectories(path.getParent());
        Path tmp=Files.createTempFile(path.getParent(),"qa-",".tmp");
        try{
            Files.write(tmp,encrypted);
            Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
    }
    static void test(){
        byte[] data="test-only".getBytes(StandardCharsets.UTF_8);
        byte[] out=protect(data);
        Tester.check(!Arrays.equals(data,out)&&Arrays.equals(data,recover(out)));
        out[out.length-1]^=1;
        try{recover(out);throw new AssertionError();}
        catch(com.sun.jna.platform.win32.Win32Exception expected){}
    }
}
