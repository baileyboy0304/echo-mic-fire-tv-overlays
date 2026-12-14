// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import me.jxl.kiosk.plugins.PluginHost;

/** Authenticated, read-only capture endpoint. No navigation or playback commands. */
final class OverlayServer implements AutoCloseable {
  private final ServerSocket server;private final OverlayCapture capture;private final byte[] viewer;
  private volatile boolean closed;
  private final Set<Socket> sockets=Collections.synchronizedSet(new HashSet<>());
  private final ThreadPoolExecutor workers=new ThreadPoolExecutor(3,3,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4));
  void captureForSettings(java.util.function.Consumer<String> complete){
    try{workers.execute(()->{try{OverlayCapture.Capture result=capture.capture("");complete.accept((result.metadata.optBoolean("capture_complete")?"Complete: ":"Incomplete: ")+result.metadata.optString("capture_id")+"; "+result.metadata.optJSONArray("errors"));}catch(Exception e){complete.accept("Capture failed: "+e.getClass().getSimpleName());}});}catch(RejectedExecutionException e){complete.accept("Capture busy; try again");}
  }
  OverlayServer(PluginHost host,OverlayCapture capture)throws IOException{
    this.capture=capture;try(InputStream in=host.openAsset("overlay-viewer.html")){viewer=read(in,262144);}
    server=new ServerSocket();server.setReuseAddress(true);server.bind(new InetSocketAddress(2327));
    Thread thread=new Thread(()->{while(!closed)try{Socket socket=server.accept();socket.setSoTimeout(15000);sockets.add(socket);try{workers.execute(()->serve(socket));}catch(RejectedExecutionException e){sockets.remove(socket);socket.close();}}catch(IOException ignored){}},"KS overlay capture");thread.setDaemon(true);thread.start();
  }
  private static byte[] read(InputStream in,int max)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] data=new byte[4096];int n;while((n=in.read(data))!=-1){if(out.size()+n>max)throw new IOException("Response too large");out.write(data,0,n);}return out.toByteArray();}
  private static String line(InputStream in)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();int c;while((c=in.read())!=-1&&c!=10){if(b.size()>8192)throw new IOException("Header too large");if(c!=13)b.write(c);}return b.toString("UTF-8");}
  private void serve(Socket socket){
    try{
      InputStream in=socket.getInputStream();String[] request=line(in).split(" ");if(request.length!=3)throw new IOException("Invalid request");
      String method=request[0],path=request[1];Map<String,String> headers=new HashMap<>();int total=0;String row;
      while(!(row=line(in)).isEmpty()){total+=row.length();if(total>16384)throw new IOException("Headers too large");int split=row.indexOf(':');if(split>0)headers.put(row.substring(0,split).toLowerCase(Locale.ROOT),row.substring(split+1).trim());}
      if(method.equals("GET")&&(path.equals("/")||path.equals("/overlay"))){respond(socket,200,"text/html; charset=utf-8",viewer);return;}
      if(headers.containsKey("transfer-encoding"))throw new IOException("Chunked requests not accepted");
      JSONObject body=new JSONObject();
      if(method.equals("POST")){
        if(!headers.getOrDefault("content-type","").startsWith("application/json"))throw new IOException("Use application/json");
        int length=Integer.parseInt(headers.getOrDefault("content-length","0"));if(length<2||length>8192)throw new IOException("Invalid request size");
        byte[] bytes=new byte[length];new DataInputStream(in).readFully(bytes);body=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
      }
      String origin=headers.get("origin");if(origin!=null&&!origin.equals("http://"+headers.get("host"))){json(socket,403,new JSONObject().put("error","cross_origin_refused"));return;}
      if(method.equals("POST")&&path.equals("/api/login")){json(socket,200,remote("/api/login",body,""));return;}
      String auth=headers.getOrDefault("authorization","");
      if(!auth.startsWith("Bearer ")||auth.length()>4096){json(socket,401,new JSONObject().put("error","authentication_required"));return;}
      remote("/api/commands/getPluginState",new JSONObject(),auth); // Validates current KS session on every request.
      if(method.equals("POST")&&path.equals("/api/overlay/captures")){
        String expected=body.optString("expected_dashboard_path","");if(!expected.isEmpty()&&!expected.startsWith("/"))expected="/"+expected;
        json(socket,200,capture.capture(expected).metadata);return;
      }
      if(method.equals("GET")&&path.startsWith("/api/overlay/captures/")){
        String name=path.substring("/api/overlay/captures/".length());boolean png=name.endsWith(".png");
        String id=png?name.substring(0,name.length()-4):name;
        if(!id.matches("[a-f0-9-]{36}")){json(socket,404,new JSONObject().put("error","capture_not_found"));return;}
        OverlayCapture.Capture result=capture.get(id);
        if(result==null){json(socket,410,new JSONObject().put("error","capture_expired").put("capture_id",id));return;}
        if(png){if(result.png==null){json(socket,404,new JSONObject().put("error","capture_has_no_image").put("capture_id",id));return;}respond(socket,200,"image/png",result.png);}
        else json(socket,200,result.metadata);
        return;
      }
      json(socket,404,new JSONObject().put("error","not_found"));
    }catch(AuthFailure e){try{json(socket,401,new JSONObject().put("error","invalid_ks_session"));}catch(Exception ignored){}}
    catch(Exception e){try{json(socket,503,new JSONObject().put("error","capture_service_failure").put("capture_complete",false).put("image_url",JSONObject.NULL).put("message",e.getClass().getSimpleName()));}catch(Exception ignored){}}
    finally{sockets.remove(socket);try{socket.close();}catch(IOException ignored){}}
  }
  private static final class AuthFailure extends IOException{}
  private static JSONObject remote(String path,JSONObject data,String auth)throws Exception{
    HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:2324"+path).openConnection();
    try{c.setConnectTimeout(3000);c.setReadTimeout(5000);c.setInstanceFollowRedirects(false);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");if(!auth.isEmpty())c.setRequestProperty("Authorization",auth);
      try(OutputStream out=c.getOutputStream()){out.write(data.toString().getBytes(StandardCharsets.UTF_8));}
      int status=c.getResponseCode();if(status==401||status==403)throw new AuthFailure();if(status!=200)throw new IOException("KS authentication service unavailable");
      try(InputStream in=c.getInputStream()){return new JSONObject(new String(read(in,2097152),StandardCharsets.UTF_8));}
    }finally{c.disconnect();}
  }
  private static void json(Socket socket,int status,JSONObject value)throws IOException{respond(socket,status,"application/json",value.toString().getBytes(StandardCharsets.UTF_8));}
  private static void respond(Socket socket,int status,String type,byte[] body)throws IOException{
    String headers="HTTP/1.1 "+status+" Response\r\nContent-Type: "+type+"\r\nContent-Length: "+body.length+"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\nConnection: close\r\n\r\n";
    OutputStream out=socket.getOutputStream();out.write(headers.getBytes(StandardCharsets.UTF_8));out.write(body);out.flush();
  }
  public void close(){closed=true;try{server.close();}catch(IOException ignored){}workers.shutdownNow();synchronized(sockets){for(Socket socket:sockets)try{socket.close();}catch(IOException ignored){}sockets.clear();}capture.close();}
}
