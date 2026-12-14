// SPDX-License-Identifier: Apache-2.0
package io.github.baileyboy0304.ksextras;

import android.graphics.*;
import android.os.*;
import android.view.*;
import android.webkit.WebView;
import java.io.*;
import java.lang.reflect.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.json.*;

/** Copies the buffers belonging to the currently attached overlay, never a second WebView.
 * All View/PixelCopy operations run on main; HTTP waits and PNG encoding do not. */
final class OverlayCapture implements AutoCloseable {
  static final class Target {
    final String key; final View view;
    Target(String key,View view){this.key=key;this.view=view;}
  }
  static final class Scene {
    final long revision; final String kind,path; final boolean ready;
    final List<Target> targets; final boolean nativeWindows;
    Scene(long rev,String kind,String path,boolean ready,List<Target> targets,boolean nativeWindows){
      this.revision=rev;this.kind=kind;this.path=path;this.ready=ready;this.targets=targets;this.nativeWindows=nativeWindows;
    }
  }
  static final class Capture {
    final JSONObject metadata; final byte[] png;
    Capture(JSONObject metadata,byte[] png){this.metadata=metadata;this.png=png;}
  }
  private final Handler main; private final Supplier<Scene> scenes;
  private final String probeJs;
  private final LinkedHashMap<String,Capture> captures=new LinkedHashMap<>();
  private volatile boolean closed;
  private final java.util.concurrent.locks.ReentrantLock lock=new java.util.concurrent.locks.ReentrantLock();
  OverlayCapture(Handler main,Supplier<Scene> scenes,String probeJs){this.main=main;this.scenes=scenes;this.probeJs=probeJs;}
  synchronized Capture get(String id){return captures.get(id);}
  Capture capture(String expected)throws Exception{
    if(!lock.tryLock())throw new IOException("Capture already in progress");
    try{return performCapture(expected);}finally{lock.unlock();}
  }
  private Capture performCapture(String expected)throws Exception{
    if(closed)throw new IOException("Capture service stopped");
    CompletableFuture<Job> promise=new CompletableFuture<>();
    main.post(()->{try{Job job=new Job(scenes.get(),expected,promise);job.start();}catch(Throwable e){promise.completeExceptionally(e);}});
    Job job=promise.get(12,TimeUnit.SECONDS);
    byte[] png=null;
    try{
      if(job.output!=null){ByteArrayOutputStream bytes=new ByteArrayOutputStream();job.output.compress(Bitmap.CompressFormat.PNG,100,bytes);png=bytes.toByteArray();}
      job.meta.put("image_url",png==null?JSONObject.NULL:"/api/overlay/captures/"+job.id+".png");
      job.meta.put("image_sha256",png==null?JSONObject.NULL:sha(png));
      job.meta.put("capture_complete",job.errors.length()==0&&png!=null);
      Capture result=new Capture(job.meta,png);synchronized(this){
      if(closed)throw new IOException("Capture service stopped");
      captures.put(job.id,result);
      long retained=0;for(Capture stored:captures.values())if(stored.png!=null)retained+=stored.png.length;
      while(captures.size()>6||(retained>24*1024*1024&&captures.size()>1)){
        Capture removed=captures.remove(captures.keySet().iterator().next());if(removed.png!=null)retained-=removed.png.length;
      }}
      return result;
    } finally {if(job.output!=null)job.output.recycle();}
  }
  public synchronized void close(){closed=true;captures.clear();}
  private static String sha(byte[] data)throws Exception{StringBuilder out=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(data))out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
  private final class Job {
    final Scene scene; final String expected,id=UUID.randomUUID().toString();
    final CompletableFuture<Job> done; final JSONObject meta=new JSONObject();
    final JSONArray errors=new JSONArray(),layers=new JSONArray(),videos=new JSONArray();
    final List<Layer> copies=new ArrayList<>();final List<WebView> webs=new ArrayList<>();
    final long start=SystemClock.elapsedRealtime(); int pending; boolean finished; Bitmap output;
    int width,height;
    Job(Scene scene,String expected,CompletableFuture<Job> done){this.scene=scene;this.expected=expected;this.done=done;}
    void error(String code,String message){try{errors.put(new JSONObject().put("code",code).put("message",message));}catch(JSONException ignored){}}
    void start()throws Exception{
      boolean visible=!scene.targets.isEmpty();
      meta.put("capture_id",id).put("captured_at",Instant.now().toString()).put("overlay_visible",visible)
          .put("overlay_kind",visible?scene.kind:JSONObject.NULL).put("dashboard_path",scene.path.isEmpty()?JSONObject.NULL:scene.path)
          .put("capture_complete",false).put("errors",errors).put("layers",layers).put("videos",videos)
          .put("plugin_version",PluginVersion.VERSION).put("capture_method","native_pixelcopy_composite");
      if(!visible){error("no_overlay","No plugin overlay is attached and visible");finish();return;}
      if(!scene.nativeWindows){error("hosted_overlay_capture_unsupported","This mode embeds overlays in KS's host window; capture is refused to avoid returning the background page");finish();return;}
      if(!expected.isEmpty()&&!expected.equals(scene.path))error("dashboard_mismatch","Visible overlay does not match expected_dashboard_path");
      if(!scene.ready)error("overlay_preparing","Requested dashboard has not finished preparation");
      Point size=new Point();scene.targets.get(0).view.getDisplay().getRealSize(size);width=size.x;height=size.y;
      if(width<1||height<1||((long)width*height)>16777216){error("invalid_dimensions","Display dimensions unavailable or too large");finish();return;}
      pending=1;
      for(Target target:scene.targets){
        View root=target.view;
        Layer window=new Layer(root,target.key,"window",0);
        List<Layer> child=new ArrayList<>();walk(root,target.key,child);
        for(Layer layer:child)if(layer.z<0)copies.add(layer);
        copies.add(window);
        for(Layer layer:child)if(layer.z>=0)copies.add(layer);
      }
      for(WebView web:webs){pending++;web.evaluateJavascript(probeJs,value->{
        if(finished)return;
        try {Object decoded=new JSONTokener(value).nextValue();JSONObject report=new JSONObject(String.valueOf(decoded));
          JSONArray rows=report.optJSONArray("videos");if(rows!=null)for(int i=0;i<rows.length();i++)videos.put(rows.get(i));
          if(report.optInt("inaccessible_frames")>0)error("frame_inspection_unavailable","Cannot verify video in a cross-origin child frame");
        }catch(Exception e){error("video_inspection_failed","Unable to inspect the live overlay video elements");}
        completedOne();
      });}
      for(Layer layer:copies){pending++;layer.copy();}
      main.postDelayed(()->{if(!finished){error("capture_timeout","Native layer capture did not complete within 8 seconds");finish();}},8000);
      completedOne();
    }
    void walk(View v,String key,List<Layer> out)throws Exception{
      if(!visible(v))return;
      if(v instanceof WebView)webs.add((WebView)v);
      if(v instanceof SurfaceView){
        int z=-2;try{Field f=SurfaceView.class.getDeclaredField("mSubLayer");f.setAccessible(true);z=f.getInt(v);}catch(Exception e){
          try{Method m=SurfaceView.class.getDeclaredMethod("isAboveParent");m.setAccessible(true);z=Boolean.TRUE.equals(m.invoke(v))?1:-2;}
          catch(Exception second){z=Integer.MIN_VALUE;}
        }
        out.add(new Layer(v,key,"surface",z));
      }
      if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)walk(g.getChildAt(i),key,out);}
    }
    void completedOne(){if(--pending==0)finish();}
    void finish(){
      if(finished)return;finished=true;
      try{
        Scene now=scenes.get();
        if(now.revision!=scene.revision||!now.path.equals(scene.path)||!sameTargets(scene,now))error("overlay_changed","Overlay changed during capture; retry for a fresh scene");
        for(Layer layer:copies){
          int[] xy=new int[2];layer.view.getLocationOnScreen(xy);
          if(!visible(layer.view)||!layer.bounds.equals(new Rect(xy[0],xy[1],xy[0]+layer.view.getWidth(),xy[1]+layer.view.getHeight())))
            error("layer_changed","Overlay layer visibility or geometry changed during capture; retry");
        }
        int surfaceCount=0;
        for(Layer layer:copies)if(layer.type.equals("surface")&&layer.ok)surfaceCount++;
        for(Layer layer:copies)if(layer.type.equals("surface")&&layer.z==Integer.MIN_VALUE&&layer.ok){
          Layer window=null;for(Layer candidate:copies)if(candidate.type.equals("window")&&candidate.key.equals(layer.key))window=candidate;
          boolean overlaps=window==null||!window.ok;
          if(!overlaps){Rect r=new Rect(layer.bounds);r.intersect(window.bounds);int w=r.width(),h=r.height();
            if(w>0&&h>0){int[] pixels=new int[w*h];window.bitmap.getPixels(pixels,0,w,r.left-window.bounds.left,r.top-window.bounds.top,w,h);for(int pixel:pixels)if(Color.alpha(pixel)>0){overlaps=true;break;}}}
          if(overlaps)error("surface_order_unknown","Fire OS hides surface order and window pixels overlap the video; composition cannot be certified");
          else layer.info.put("order_verified_by","no overlapping window pixels; under/over composition is identical");
        }
        // Video must have an observed native surface. A WebView-only image is never proof of video capture.
        for(int i=0;i<videos.length();i++){
          JSONObject video=videos.getJSONObject(i);
          if(video.optInt("ready_state")<2||video.optInt("video_width")==0)error("video_not_ready","Visible video has no decoded frame");
          if(surfaceCount<videos.length())error("video_layer_unverified","Not every visible HTML video has a successfully copied native surface");
        }
        if(width>0&&height>0&&!copies.isEmpty()){
          output=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(output);
          for(Layer layer:copies){
            if(layer.bitmap!=null&&layer.ok){canvas.save();clip(canvas,layer.view);canvas.drawBitmap(layer.bitmap,null,layer.bounds,null);canvas.restore();}
          }
          int nonzero=0;for(int y=0;y<height;y+=8)for(int x=0;x<width;x+=8)if(Color.alpha(output.getPixel(x,y))>0)nonzero++;
          if(nonzero==0){error("empty_capture","All captured overlay pixels are transparent");output.recycle();output=null;}
        }
        meta.put("width",width).put("height",height).put("capture_finished_at",Instant.now().toString())
            .put("capture_duration_ms",SystemClock.elapsedRealtime()-start).put("native_video_surfaces",surfaceCount);
      }catch(Exception e){error("composition_failed",e.getClass().getSimpleName()+": "+e.getMessage());}
      for(Layer layer:copies)if(layer.bitmap!=null&&!layer.inFlight){layer.bitmap.recycle();layer.bitmap=null;}
      done.complete(this);
    }
    final class Layer {
      final View view;final String key,type;final int z;final Rect bounds=new Rect();
      Bitmap bitmap;boolean ok,inFlight;JSONObject info=new JSONObject();
      Layer(View view,String key,String type,int z)throws Exception{
        this.view=view;this.key=key;this.type=type;this.z=z;
        int[] xy=new int[2];view.getLocationOnScreen(xy);bounds.set(xy[0],xy[1],xy[0]+view.getWidth(),xy[1]+view.getHeight());
        info.put("overlay",key).put("type",type).put("view_class",view.getClass().getName()).put("z",z)
            .put("x",bounds.left).put("y",bounds.top).put("width",bounds.width()).put("height",bounds.height());layers.put(info);
      }
      void copy(){
        try{
          if(bounds.width()<1||bounds.height()<1||((long)bounds.width()*bounds.height())>16777216)throw new IOException("Invalid layer size");
          bitmap=Bitmap.createBitmap(bounds.width(),bounds.height(),Bitmap.Config.ARGB_8888);inFlight=true;
          PixelCopy.OnPixelCopyFinishedListener result=code->{
            inFlight=false;
            if(finished){bitmap.recycle();bitmap=null;return;}
            try{
              info.put("pixelcopy_result",code);ok=code==PixelCopy.SUCCESS;
              if(code==PixelCopy.ERROR_SOURCE_NO_DATA&&type.equals("surface")&&view.getClass().getName().contains("SurfaceViewOverlayCore"))
                info.put("excluded_reason","Chromium surface has no queued buffer; live HTML video coverage is checked separately");
              else if(!ok)error("layer_copy_failed",key+" "+type+" PixelCopy result="+code+" (1=unknown, 2=timeout, 3=no queued buffer, 4=invalid/protected source, 5=invalid destination)");
              else if(type.equals("surface")){
                int first=bitmap.getPixel(bitmap.getWidth()/2,bitmap.getHeight()/2),different=0,opaque=0;
                for(int y=0;y<bitmap.getHeight();y+=8)for(int x=0;x<bitmap.getWidth();x+=8){int c=bitmap.getPixel(x,y);if(Color.alpha(c)>0)opaque++;if(c!=first)different++;}
                info.put("opaque_samples",opaque).put("varying_samples",different);
                if(opaque==0||different==0)error("empty_video_layer","Video surface is transparent or uniform; cannot certify its content");
              }
            }catch(Exception e){error("layer_validation_failed",e.getClass().getSimpleName());}
            completedOne();
          };
          if(view instanceof SurfaceView)PixelCopy.request((SurfaceView)view,bitmap,result,main);
          else{
            Method method=View.class.getDeclaredMethod("getViewRootImpl");method.setAccessible(true);Object root=method.invoke(view);
            Field field=root.getClass().getDeclaredField("mSurface");field.setAccessible(true);android.view.Surface source=(android.view.Surface)field.get(root);
            int[] xy=new int[2];view.getLocationInWindow(xy);Rect sourceRect=new Rect(xy[0],xy[1],xy[0]+view.getWidth(),xy[1]+view.getHeight());
            PixelCopy.request(source,sourceRect,bitmap,result,main);
          }
        }catch(Exception e){inFlight=false;error("layer_capture_unavailable",key+" "+type+": "+e.getClass().getSimpleName()+" "+e.getMessage());completedOne();}
      }
    }
  }
  private static boolean sameTargets(Scene a,Scene b){if(a.targets.size()!=b.targets.size())return false;for(int i=0;i<a.targets.size();i++)if(a.targets.get(i).view!=b.targets.get(i).view)return false;return true;}
  static boolean visible(View view){if(view==null||!view.isAttachedToWindow()||!view.isShown())return false;View v=view;while(v!=null){if(v.getAlpha()<.99f)return false;v=v.getParent() instanceof View?(View)v.getParent():null;}return view.getGlobalVisibleRect(new Rect());}
  private static void clip(Canvas canvas,View view){
    View v=view;
    while(v!=null){
      int[] xy=new int[2];v.getLocationOnScreen(xy);
      if(v==view||(v instanceof ViewGroup&&((ViewGroup)v).getClipChildren()))canvas.clipRect(xy[0],xy[1],xy[0]+v.getWidth(),xy[1]+v.getHeight());
      if(v.getClipToOutline()&&v.getOutlineProvider()!=null){Outline outline=new Outline();v.getOutlineProvider().getOutline(v,outline);Rect r=new Rect();if(outline.getRect(r)){Path path=new Path();path.addRoundRect(new RectF(r.left+xy[0],r.top+xy[1],r.right+xy[0],r.bottom+xy[1]),outline.getRadius(),outline.getRadius(),Path.Direction.CW);canvas.clipPath(path);}}
      v=v.getParent() instanceof View?(View)v.getParent():null;
    }
  }
}
