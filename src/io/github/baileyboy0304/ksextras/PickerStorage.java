// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import android.os.Handler;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.Provider;
import java.util.*;
import java.util.concurrent.*;
import me.jxl.kiosk.plugins.PluginHost;
import org.json.*;
import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.*;

/** Explicit saves only. Add-on credentials exist in memory, never in settings/exports/logs. */
final class PickerStorage {
  static final String FOLDER="ks-quick-controls";
  private final PickerControls commands;
  private final Handler main;
  PickerStorage(PickerControls commands,Handler main){this.commands=commands;this.main=main;}

  private JSONObject call(String command,Map<String,Object> args)throws Exception{
    CountDownLatch ready=new CountDownLatch(1);Object[] result=new Object[2];
    main.post(()->{PluginHost.CommandCallback cb=(ok,data,error)->{result[0]=ok?data:null;result[1]=ok?null:Boolean.TRUE;ready.countDown();};
      if(command==null)commands.haCall(args,cb);else commands.executeCommand(command,args,cb);
    });
    if(!ready.await(30,TimeUnit.SECONDS))throw new IOException("Home Assistant did not respond. Try again.");
    if(result[1]!=null)throw new IOException("Cannot access the add-on. Connect KS to Home Assistant with an administrator account and start the selected add-on.");
    if(!(result[0] instanceof Map))throw new IOException("Unexpected Home Assistant response");
    return new JSONObject((Map<?,?>)result[0]);
  }
  private JSONObject supervisor(String endpoint,String method)throws Exception{
    return call(null,PickerControls.map("type","supervisor/api","endpoint",endpoint,"method",method));
  }
  String deviceName()throws Exception{return call("getDeviceInfo",Collections.emptyMap()).getString("name");}
  static String method(JSONObject values)throws IOException{
    String method=values.optString("pickerStorageMethod","File Editor");
    if(!method.equals("File Editor")&&!method.equals("Samba"))throw new IOException("Choose File Editor or Samba");
    return method;
  }
  static String filename(String deviceName){
    String name=deviceName.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*%#]","_").trim().replaceAll("[. ]+$","");
    if(name.length()>100)name=name.substring(0,100);
    if(name.isEmpty()||name.equals(".")||name.equals(".."))name="KS device";
    if(name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?"))name="KS "+name;
    return name+".json";
  }
  static String checkedName(String name)throws IOException{
    if(!name.endsWith(".json")||!filename(name.substring(0,name.length()-5)).equals(name))throw new IOException("Choose a picker file from the saved list");
    return name;
  }
  interface Backend extends AutoCloseable {
    List<String> list()throws Exception;
    String read(String name)throws Exception;
    void write(String name,String text)throws Exception;
    void close()throws Exception;
  }
  private Backend open(String method)throws Exception{
    String addon=method.equals("Samba")?"core_samba":"core_configurator";
    JSONObject info=supervisor("/addons/"+addon+"/info","get");
    if(!"started".equals(info.optString("state")))throw new IOException("Install and start the "+method+" add-on in Home Assistant.");
    JSONObject dashboard=call("getDashboardState",Collections.emptyMap());
    URI origin=new URI(dashboard.optString("homeAssistantUrl"));
    if(!Arrays.asList("http","https").contains(origin.getScheme())||origin.getHost()==null||origin.getUserInfo()!=null)throw new IOException("Configure the Home Assistant address in KS first.");
    if(method.equals("Samba"))return new Samba(origin.getHost(),info.getJSONObject("options"));
    String ingress=info.optString("ingress_url");
    if(!ingress.startsWith("/api/hassio_ingress/")||ingress.contains("..")||ingress.contains("?"))throw new IOException("File Editor ingress is unavailable. Start the add-on.");
    String session=supervisor("/ingress/session","post").getString("session");
    return new Editor(new URI(origin.getScheme(),null,origin.getHost(),origin.getPort(),ingress+"/",null,null).toURL(),session);
  }
  synchronized JSONObject operate(String operation,String method,String name,JSONObject export)throws Exception{
    try(Backend backend=open(method)){
      if(operation.equals("load")){String text=backend.read(checkedName(name));JSONObject file=new JSONObject(text);PickerTransfer.validate(file);return file;}
      if(operation.equals("save")){
        PickerTransfer.validate(export);String device=export.getString("deviceName");String target=filename(device);
        // Never overwrite a file owned by a different (colliding, sanitized) device name.
        if(backend.list().contains(target)){
          JSONObject previous=new JSONObject(backend.read(target));PickerTransfer.validate(previous);
          if(!device.equals(previous.optString("deviceName",device)))throw new IOException("Another device uses this filename. Give this unit a distinct KS device name.");
        }
        String text=export.toString(2)+"\n";backend.write(target,text);
        if(!text.equals(backend.read(target)))throw new IOException("Saved file readback differs. Try saving again.");
        return new JSONObject().put("ok",true).put("filename",target);
      }
      return new JSONObject().put("method",method).put("folder","www/"+FOLDER+"/").put("files",new JSONArray(backend.list()));
    }catch(IOException e){throw e;}catch(Exception e){throw new IOException("Cannot access "+method+" storage. Check the add-on is running and KS has administrator access.");}
  }
  static byte[] bytes(InputStream in,int max)throws IOException{
    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;
    while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("Picker file is too large");out.write(b,0,n);}return out.toByteArray();
  }
  private static List<String> sorted(Collection<String> names){List<String> result=new ArrayList<>();for(String name:names)try{result.add(checkedName(name));}catch(IOException ignored){}Collections.sort(result,String.CASE_INSENSITIVE_ORDER);return result;}
  private static String enc(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}

  private static final class Editor implements Backend {
    private final URL base;private final String session;
    private static final String DIR="/homeassistant/www/"+FOLDER;
    Editor(URL base,String session)throws Exception{
      this.base=base;this.session=session;
      // newfolder uses makedirs, including www. Existing directories are harmless;
      // a successful list verifies that creation/access actually worked.
      post("api/newfolder",PickerControls.map("path","/homeassistant","name","www/"+FOLDER),false);
      list();
    }
    private String request(String path,String data)throws Exception{
      HttpURLConnection c=(HttpURLConnection)new URL(base,path).openConnection();
      try{c.setConnectTimeout(8000);c.setReadTimeout(15000);c.setInstanceFollowRedirects(false);c.setRequestProperty("Cookie","ingress_session="+session);
        if(data!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");try(OutputStream out=c.getOutputStream()){out.write(data.getBytes(StandardCharsets.UTF_8));}}
        if(c.getResponseCode()!=200)throw new IOException("File Editor refused access. Check it is running and reconnect KS to Home Assistant.");
        try(InputStream in=c.getInputStream()){return new String(bytes(in,262144),StandardCharsets.UTF_8);}
      }finally{c.disconnect();}
    }
    private void post(String path,Map<String,Object> args,boolean check)throws Exception{
      StringBuilder b=new StringBuilder();for(Map.Entry<String,Object> arg:args.entrySet()){if(b.length()>0)b.append('&');b.append(enc(arg.getKey())).append('=').append(enc(String.valueOf(arg.getValue())));}
      JSONObject result=new JSONObject(request(path,b.toString()));
      if(check&&result.optBoolean("error",true))throw new IOException("File Editor could not save the picker. Check write access to www/"+FOLDER+".");
    }
    public List<String> list()throws Exception{
      JSONObject result=new JSONObject(request("api/listdir?path="+enc(DIR),null));
      JSONArray rows=result.optJSONArray("content");if(rows==null)throw new IOException("Cannot create or read www/"+FOLDER+" in File Editor.");
      List<String> names=new ArrayList<>();for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if("file".equals(row.optString("type")))names.add(row.getString("name"));}return sorted(names);
    }
    public String read(String name)throws Exception{return request("api/file?filename="+enc(DIR+"/"+checkedName(name)),null);}
    public void write(String name,String text)throws Exception{
      checkedName(name);String temp=".ks-write-"+UUID.randomUUID()+".tmp";
      try{
        post("api/save",PickerControls.map("filename",DIR+"/"+temp,"text",text),true);
        if(!text.equals(request("api/file?filename="+enc(DIR+"/"+temp),null)))throw new IOException("Temporary picker file failed verification");
        post("api/rename",PickerControls.map("src",DIR+"/"+temp,"dstfilename",name),true);
      }finally{try{post("api/delete",PickerControls.map("path",DIR+"/"+temp),false);}catch(Exception ignored){}}
    }
    public void close(){}
  }

  private static final class Samba implements Backend {
    private final CIFSContext context;private final SmbFile dir;
    private static synchronized void crypto(){
      if(cryptoReady)return;
      Provider provider=new Provider("KS-SMB-MD4",1.0,"MD4 for SMB NTLM authentication"){};
      provider.put("MessageDigest.MD4",org.bouncycastle.jcajce.provider.digest.MD4.Digest.class.getName());
      jcifs.util.Crypto.initProvider(provider);cryptoReady=true;
    }
    private static boolean cryptoReady;
    Samba(String host,JSONObject options)throws Exception{
      crypto();Properties props=new Properties();props.setProperty("jcifs.smb.client.minVersion","SMB202");props.setProperty("jcifs.smb.client.maxVersion","SMB210");
      props.setProperty("jcifs.smb.client.connTimeout","8000");props.setProperty("jcifs.smb.client.responseTimeout","10000");props.setProperty("jcifs.smb.client.soTimeout","15000");
      String user=options.optString("username"),password=options.optString("password");
      if(user.isEmpty()||password.isEmpty())throw new IOException("Set a username and password in the Samba add-on and enable its config share.");
      context=new BaseContext(new PropertyConfiguration(props)).withCredentials(new NtlmPasswordAuthenticator(options.optString("workgroup","WORKGROUP"),user,password));
      dir=new SmbFile("smb://"+(host.contains(":")?"["+host+"]":host)+"/config/www/"+FOLDER+"/",context);
      try{if(!dir.exists())dir.mkdirs();}catch(Exception e){close();String reason="";for(Throwable cause=e;cause!=null;cause=cause.getCause()){reason+=" "+cause.getClass().getSimpleName();if(cause instanceof SmbException)reason+=" 0x"+Integer.toHexString(((SmbException)cause).getNtStatus());}throw new IOException("Cannot reach Samba's config share. Enable that share and allow this Cube's network in the Samba add-on. ("+reason.trim()+")");}
    }
    public List<String> list()throws Exception{return sorted(Arrays.asList(dir.list()));}
    public String read(String name)throws Exception{try(SmbFile file=new SmbFile(dir,checkedName(name));InputStream in=file.getInputStream()){return new String(bytes(in,262144),StandardCharsets.UTF_8);}}
    public void write(String name,String text)throws Exception{
      try(SmbFile temp=new SmbFile(dir,".ks-write-"+UUID.randomUUID()+".tmp");SmbFile target=new SmbFile(dir,checkedName(name))){
        try{try(OutputStream out=temp.getOutputStream()){out.write(text.getBytes(StandardCharsets.UTF_8));}
          try(InputStream in=temp.getInputStream()){if(!text.equals(new String(bytes(in,262144),StandardCharsets.UTF_8)))throw new IOException("Temporary picker file failed verification");}
          temp.renameTo(target,true);
        }finally{if(temp.exists())temp.delete();}
      }
    }
    public void close()throws Exception{dir.close();context.close();}
  }
}
