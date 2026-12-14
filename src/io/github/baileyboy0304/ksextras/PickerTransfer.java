// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import me.jxl.kiosk.plugins.PluginHost;

/** Small LAN file-transfer UI. All data operations require KS Remote Admin authentication.
 * The only write is a user-requested update of this plugin's picker title and rows.
 * No credentials are persisted and no remote URL is accepted by the proxy. */
final class PickerTransfer implements AutoCloseable {
  private final ServerSocket server;
  private final byte[] page;
  private final Set<Socket> sockets=Collections.synchronizedSet(new HashSet<>());
  private final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4));
  private volatile boolean closed;
  PickerTransfer(PluginHost host,PickerControls controls,android.os.Handler main)throws IOException{
    storage=new PickerStorage(controls,main);
    try(InputStream in=host.openAsset("picker-transfer.html")){page=read(in,262144);}
    server=new ServerSocket();server.setReuseAddress(true);server.bind(new InetSocketAddress(2326));
    Thread accept=new Thread(()->{while(!closed)try{Socket s=server.accept();s.setSoTimeout(10000);sockets.add(s);try{workers.execute(()->serve(s));}catch(RejectedExecutionException e){sockets.remove(s);s.close();}}catch(IOException ignored){}} ,"KS picker transfer");accept.setDaemon(true);accept.start();
  }
  private final PickerStorage storage;
  private static byte[] read(InputStream in,int max)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] data=new byte[4096];int n;while((n=in.read(data))!=-1){if(b.size()+n>max)throw new IOException("Response too large");b.write(data,0,n);}return b.toByteArray();}
  private static String line(InputStream in)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();int c;while((c=in.read())!=-1&&c!=10){if(b.size()>8192)throw new IOException("Header too large");if(c!=13)b.write(c);}return b.toString("UTF-8");}
  private void serve(Socket socket){
    try{Socket s=socket;InputStream in=s.getInputStream();String[] request=line(in).split(" ");if(request.length!=3){respond(s,400,"text/plain","Invalid request".getBytes(StandardCharsets.UTF_8));return;}
      Map<String,String> headers=new HashMap<>();int total=0;String row;while(!(row=line(in)).isEmpty()){total+=row.length();if(total>16384)throw new IOException("Headers too large");int split=row.indexOf(':');if(split>0)headers.put(row.substring(0,split).toLowerCase(Locale.ROOT),row.substring(split+1).trim());}
      if("GET".equals(request[0])&&"/".equals(request[1])){respond(s,200,"text/html; charset=utf-8",page);return;}
      String origin=headers.get("origin"),host=headers.get("host");
      if(!"POST".equals(request[0])||headers.containsKey("transfer-encoding")||(origin!=null&&!origin.equals("http://"+host))||!headers.getOrDefault("content-type","").startsWith("application/json")){respond(s,403,"text/plain","Request refused".getBytes(StandardCharsets.UTF_8));return;}
      int length=Integer.parseInt(headers.getOrDefault("content-length","0"));if(length<2||length>262144)throw new IOException("Invalid file size");byte[] body=new byte[length];new DataInputStream(in).readFully(body);JSONObject input=new JSONObject(new String(body,StandardCharsets.UTF_8));
      String auth=headers.getOrDefault("authorization","");JSONObject output;
      if("/login".equals(request[1]))output=remote("/api/login",input,"");
      else {
        if(!auth.startsWith("Bearer ")||auth.length()>4096)throw new IOException("Sign in with the KS Remote Admin password");
        JSONObject plugin=current(auth);
        if("/export".equals(request[1]))output=deviceExport(plugin,auth);
        else if("/storage".equals(request[1]))output=storage.operate("list",PickerStorage.method(plugin.getJSONObject("values")),"",null);
        else if("/storage-method".equals(request[1])){
          String method=PickerStorage.method(new JSONObject().put("pickerStorageMethod",input.getString("method")));
          remote("/api/commands/configurePlugin",new JSONObject().put("id","echo-mic-fire-tv-overlays").put("patch",true).put("values",new JSONObject().put("pickerStorageMethod",method)),auth);
          output=new JSONObject().put("ok",true).put("method",method);
        }
        else if("/save-ha".equals(request[1]))output=storage.operate("save",PickerStorage.method(plugin.getJSONObject("values")),"",deviceExport(plugin,auth));
        else if("/load-ha".equals(request[1]))output=storage.operate("load",PickerStorage.method(plugin.getJSONObject("values")),input.getString("filename"),null);
        else if("/import".equals(request[1])){
          JSONObject values=validate(input);
          remote("/api/commands/configurePlugin",new JSONObject().put("id","echo-mic-fire-tv-overlays").put("patch",true).put("values",values),auth);
          JSONObject actual=export(current(auth));
          if(!convert(actual.getJSONObject("settings")).equals(convert(values)))throw new IOException("Import readback differs; check settings");
          output=new JSONObject().put("ok",true).put("tiles",values.getJSONArray("pickerTiles").length());
        }else throw new IOException("Unknown operation");
      }
      respond(s,200,"application/json",output.toString().getBytes(StandardCharsets.UTF_8));
    }catch(Exception e){try{respond(socket,400,"application/json",new JSONObject().put("error",e instanceof IOException?e.getMessage():"Invalid transfer file or request").toString().getBytes(StandardCharsets.UTF_8));}catch(Exception ignored){}}
    finally{sockets.remove(socket);try{socket.close();}catch(IOException ignored){}}
  }
  private static JSONObject remote(String path,JSONObject data,String auth)throws Exception{
    HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:2324"+path).openConnection();
    try{c.setConnectTimeout(5000);c.setReadTimeout(20000);c.setInstanceFollowRedirects(false);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");if(!auth.isEmpty())c.setRequestProperty("Authorization",auth);try(OutputStream out=c.getOutputStream()){out.write(data.toString().getBytes(StandardCharsets.UTF_8));}
      if(c.getResponseCode()!=200)throw new IOException("KS refused the request ("+c.getResponseCode()+"). Check your Remote Admin password/session.");
      JSONObject result;try(InputStream in=c.getInputStream()){result=new JSONObject(new String(read(in,2097152),StandardCharsets.UTF_8));}
      if(result.has("ok")&&!result.optBoolean("ok"))throw new IOException("KS rejected this settings update");return result;
    }finally{c.disconnect();}
  }
  private static JSONObject current(String auth)throws Exception{JSONArray plugins=remote("/api/commands/getPluginState",new JSONObject(),auth).getJSONObject("data").getJSONArray("plugins");for(int i=0;i<plugins.length();i++)if("echo-mic-fire-tv-overlays".equals(plugins.getJSONObject(i).optString("id")))return plugins.getJSONObject(i);throw new IOException("Echo Mic and Fire TV Overlays is not installed");}
  private static JSONObject export(JSONObject plugin)throws JSONException{JSONObject saved=plugin.getJSONObject("values");return new JSONObject().put("format","ks-quick-controls").put("version",1).put("pluginVersion",plugin.optString("version")).put("settings",new JSONObject().put("pickerTitle",saved.optString("pickerTitle","Quick controls")).put("pickerTiles",saved.optJSONArray("pickerTiles")==null?new JSONArray():saved.getJSONArray("pickerTiles")));}
  private static JSONObject deviceExport(JSONObject plugin,String auth)throws Exception{
    String name=remote("/api/commands/getDeviceInfo",new JSONObject(),auth).getJSONObject("data").getString("name");
    return export(plugin).put("deviceName",name).put("filename",PickerStorage.filename(name)).put("storageMethod",PickerStorage.method(plugin.getJSONObject("values")));
  }
  static JSONObject validate(JSONObject file)throws Exception{
    if(!"ks-quick-controls".equals(file.optString("format"))||file.optInt("version")!=1)throw new IOException("Choose a supported Overlay Quick Controls export");
    JSONObject values=file.getJSONObject("settings");String title=values.getString("pickerTitle");JSONArray rows=values.getJSONArray("pickerTiles");
    if(title.trim().isEmpty()||title.length()>160||rows.length()>16)throw new IOException("Use a title and no more than 16 tiles");
    // Older exports used a separate single-room field. Import it into the sole device list.
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.getJSONObject(i);JSONArray group=row.optJSONArray("heatingRooms");
      if("Action".equals(row.optString("kind"))||(row.optJSONObject("runAction")!=null&&row.getJSONObject("runAction").length()>0))
        throw new IOException("This file contains automation/script tiles, which are not supported in this version. No settings changed.");
      row.remove("runAction");
      if("Heating".equals(row.optString("kind"))&&(group==null||group.length()==0)&&!row.optString("roomEntity").isEmpty())
        row.put("heatingRooms",new JSONArray().put(new JSONObject().put("entity",row.getString("roomEntity"))));
      row.remove("roomEntity");
    }
    List<Object> list=new ArrayList<>();for(int i=0;i<rows.length();i++)list.add(convert(rows.getJSONObject(i)));
    if(PickerModel.tiles(list).size()!=rows.length())throw new IOException("A tile has an invalid target, action or heating group");
    return new JSONObject().put("pickerTitle",title).put("pickerTiles",rows);
  }
  static Object convert(Object v)throws JSONException{if(v instanceof JSONObject){JSONObject o=(JSONObject)v;Map<String,Object> m=new LinkedHashMap<>();Iterator<String> keys=o.keys();while(keys.hasNext()){String key=keys.next();m.put(key,convert(o.get(key)));}return m;}if(v instanceof JSONArray){List<Object> list=new ArrayList<>();JSONArray a=(JSONArray)v;for(int i=0;i<a.length();i++)list.add(convert(a.get(i)));return list;}return v==JSONObject.NULL?null:v;}
  private static void respond(Socket s,int status,String type,byte[] body)throws IOException{OutputStream out=s.getOutputStream();String header="HTTP/1.1 "+status+" Response\r\nContent-Type: "+type+"\r\nContent-Length: "+body.length+"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\nConnection: close\r\n\r\n";out.write(header.getBytes(StandardCharsets.UTF_8));out.write(body);out.flush();}
  public void close(){closed=true;try{server.close();}catch(IOException ignored){}workers.shutdownNow();synchronized(sockets){for(Socket s:sockets)try{s.close();}catch(IOException ignored){}sockets.clear();}}
}
