import java.util.*;
import java.io.*;
import java.security.Provider;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.*;
public class SambaConnectionProbe {
  public static void main(String[] args)throws Exception {
    BufferedReader in=new BufferedReader(new InputStreamReader(System.in,"UTF-8"));
    String host=in.readLine(),domain=in.readLine(),user=in.readLine(),password=in.readLine();
    Provider p=new Provider("KS-SMB-MD4",1.0,"MD4"){};p.put("MessageDigest.MD4",org.bouncycastle.jcajce.provider.digest.MD4.Digest.class.getName());jcifs.util.Crypto.initProvider(p);
    Properties props=new Properties();props.setProperty("jcifs.smb.client.minVersion","SMB202");props.setProperty("jcifs.smb.client.maxVersion","SMB210");
    jcifs.CIFSContext context=new BaseContext(new PropertyConfiguration(props)).withCredentials(new NtlmPasswordAuthenticator(domain,user,password));try(SmbFile dir=new SmbFile("smb://"+host+"/config/www/ks-quick-controls/",context)){
      System.out.println("SMB directory exists: "+dir.exists());
      System.out.println("Picker file count: "+dir.list().length);
    }catch(Exception e){for(Throwable t=e;t!=null;t=t.getCause())System.out.println(t.getClass().getName()+": "+t.getMessage());System.exit(1);}
  }
}
