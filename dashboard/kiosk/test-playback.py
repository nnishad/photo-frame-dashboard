"""Regression checks for actual native playback callbacks using host Java fakes."""
from pathlib import Path
import subprocess
import tempfile
source=(Path(__file__).parent/'src/com/wesbos/homehq/FrescoPhotoView.java').read_text()
def member(marker):
 start=source.index(marker);opening=source.index('{',start);depth=1;end=opening+1
 while depth:
  depth+=(source[end]=='{')-(source[end]=='}');end+=1
 return source[start:end]
methods='\n'.join(member(m) for m in ['  private void clearPhotoControllers()', '  public void hide()', '  private void releaseVideoPlayer()', '  private void startVideoInternal(Uri uri)', '  public void onHostPause()', '  public void onHostResume()'])
java='''public class PlaybackTest {
 static final int LAYER_TYPE_NONE=0,GONE=8;
 static class Uri {}
 static class Log {static void w(String t,String m){} static void w(String t,String m,Exception e){}}
 static class SimpleDraweeView {int cleared;void setController(Object c){cleared++;}void setLayerType(int i,Object p){}void setTranslationX(float x){}}
 static class Animator {boolean canceled;void cancel(){canceled=true;}void pause(){}void resume(){}}
 static class VideoView {void setVisibility(int v){}}
 static class MediaPlayer {
  interface Prepared {void call(MediaPlayer p);} interface Size {void call(MediaPlayer p,int w,int h);} interface Error {boolean call(MediaPlayer p,int w,int h);}
  Prepared prepared;Size size;Error error;int starts,releases,pauses;static boolean fail;
  void setOnPreparedListener(Prepared l){prepared=l;}void setOnVideoSizeChangedListener(Size l){size=l;}void setOnErrorListener(Error l){error=l;}
  void setDataSource(Object c,Uri u){}void setSurface(Object s){}void setLooping(boolean b){}void setVolume(float l,float r){}
  void prepareAsync(){if(fail)throw new IllegalStateException();}void release(){releases++;}void start(){starts++;}void pause(){pauses++;}int getVideoWidth(){return 1280;}int getVideoHeight(){return 720;}
 }
 boolean hostResumed=true,videoPrepared;
 MediaPlayer mediaPlayer;Object videoSurface=new Object();Uri pendingVideoUri;
 SimpleDraweeView bgLeft=new SimpleDraweeView(),bgRight=new SimpleDraweeView();
 SimpleDraweeView[] fgViews={new SimpleDraweeView(),new SimpleDraweeView(),new SimpleDraweeView()};
 Animator panoAnim;VideoView videoView=new VideoView();String lastRenderKey="";
 Object getContext(){return this;}void setVisibility(int v){}void updateVideoTransform(int w,int h){}
'''+methods+'''
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  PlaybackTest t=new PlaybackTest();t.startVideoInternal(new Uri());MediaPlayer old=t.mediaPlayer;
  MediaPlayer.Prepared latePrepared=old.prepared;MediaPlayer.Error lateError=old.error;
  t.startVideoInternal(new Uri());MediaPlayer current=t.mediaPlayer;check(old.releases==1);
  latePrepared.call(old);lateError.call(old,1,2);check(old.starts==0&&t.mediaPlayer==current&&current.releases==0);
  t.onHostPause();current.prepared.call(current);check(current.starts==0);
  t.onHostResume();check(current.starts==1);t.onHostPause();check(current.pauses==1);
  t.panoAnim=new Animator();Animator animation=t.panoAnim;t.hide();check(animation.canceled&&t.mediaPlayer==null&&current.releases==1);
  check(t.bgLeft.cleared==1&&t.bgRight.cleared==1);for(SimpleDraweeView view:t.fgViews)check(view.cleared==1);
  t.hide();check(current.releases==1);
  MediaPlayer.fail=true;t.startVideoInternal(new Uri());check(t.mediaPlayer==null);
  t.videoSurface=null;t.startVideoInternal(new Uri());check(t.pendingVideoUri!=null&&t.mediaPlayer==null);t.hide();check(t.pendingVideoUri==null);
  System.out.println("PASS stale callbacks, single release, image/animation cleanup, preparation failure, pending surface cleanup");
 }
}'''
with tempfile.TemporaryDirectory() as folder:
 path=Path(folder)/'PlaybackTest.java';path.write_text(java)
 subprocess.run(['javac',str(path)],check=True)
 subprocess.run(['java','-cp',folder,'PlaybackTest'],check=True)
