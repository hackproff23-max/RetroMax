package org.retromax;

import android.app.Activity;
import android.graphics.Color;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class GameActivity extends Activity {
    private GLSurfaceView gl;
    private PadView pad;
    private volatile boolean loaded;
    private volatile boolean audioOn;
    private AudioTrack track;
    private Thread audioThread;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Native.setLog(new File(getFilesDir(), "last_run.log").getAbsolutePath());
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    Native.stage("ERRO Java: " + e + (e.getCause() != null ? " / causa: " + e.getCause() : ""));
                } catch (Throwable ignored) { }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        final String system = getIntent().getStringExtra("system");
        final String rom = getIntent().getStringExtra("rom");
        final boolean es3 = "n64".equals(system);
        String ck = getIntent().getStringExtra("core");
        final String core = getApplicationInfo().nativeLibraryDir + "/libcore_" + (ck != null ? ck : system) + ".so";
        final File sys = new File(getFilesDir(), "system");
        File sv = getExternalFilesDir("saves");
        final File save = sv != null ? sv : new File(getFilesDir(), "saves");
        sys.mkdirs();
        save.mkdirs();

        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(es3 ? 3 : 2);
        gl.setPreserveEGLContextOnPause(true);
        gl.setRenderer(new GLSurfaceView.Renderer() {
            int w, h;
            @Override public void onSurfaceCreated(GL10 g, EGLConfig c) {
                Native.glInit(es3);
                loaded = Native.load(core, rom, sys.getAbsolutePath(), save.getAbsolutePath());
                runOnUiThread(new Runnable() { @Override public void run() {
                    if (loaded) startAudio();
                    else {
                        Toast.makeText(GameActivity.this, "Não foi possível iniciar esse jogo", Toast.LENGTH_LONG).show();
                        finish();
                    }
                } });
            }
            @Override public void onSurfaceChanged(GL10 g, int W, int H) { w = W; h = H; }
            @Override public void onDrawFrame(GL10 g) { Native.frame(w, h); }
        });

        pad = new PadView(this, system);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(gl);
        root.addView(pad);
        setContentView(root);
    }

    private synchronized void startAudio() {
        stopAudio();
        int sr = Native.sampleRate();
        if (sr <= 0) sr = 44100;
        int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack(AudioManager.STREAM_MUSIC, sr, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192), AudioTrack.MODE_STREAM);
        track.play();
        audioOn = true;
        final AudioTrack t = track;
        audioThread = new Thread(new Runnable() {
            @Override public void run() {
                short[] buf = new short[1024];
                while (audioOn) {
                    int n = Native.readAudio(buf, buf.length);
                    if (n > 0) t.write(buf, 0, n);
                    else try { Thread.sleep(3); } catch (InterruptedException e) { return; }
                }
            }
        });
        audioThread.start();
    }

    private synchronized void stopAudio() {
        audioOn = false;
        if (audioThread != null) { try { audioThread.join(200); } catch (InterruptedException ignored) {} audioThread = null; }
        if (track != null) { try { track.stop(); track.release(); } catch (Exception ignored) {} track = null; }
    }

    @Override protected void onResume() {
        super.onResume();
        gl.onResume();
        if (loaded) startAudio();
    }

    @Override protected void onPause() {
        gl.onPause();
        stopAudio();
        if (loaded) Native.saveSram();
        Native.stage(isFinishing() ? "FIM" : "PAUSA");
        super.onPause();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) android.os.Process.killProcess(android.os.Process.myPid());
    }

    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // controle físico
    private int bit(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP: return PadView.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return PadView.DN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return PadView.LF;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return PadView.RT;
            case KeyEvent.KEYCODE_BUTTON_A: return PadView.B;
            case KeyEvent.KEYCODE_BUTTON_B: return PadView.A;
            case KeyEvent.KEYCODE_BUTTON_X: return PadView.Y;
            case KeyEvent.KEYCODE_BUTTON_Y: return PadView.X;
            case KeyEvent.KEYCODE_BUTTON_L1: return PadView.L;
            case KeyEvent.KEYCODE_BUTTON_R1: return PadView.R;
            case KeyEvent.KEYCODE_BUTTON_L2: return PadView.L2;
            case KeyEvent.KEYCODE_BUTTON_R2: return PadView.R2;
            case KeyEvent.KEYCODE_BUTTON_START: return PadView.STA;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return PadView.SEL;
            default: return 0;
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int b = bit(e.getKeyCode());
        if (b == 0) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) pad.setExtra(b, true);
        else if (e.getAction() == KeyEvent.ACTION_UP) pad.setExtra(b, false);
        return true;
    }

    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & android.view.InputDevice.SOURCE_JOYSTICK) != 0 && e.getAction() == MotionEvent.ACTION_MOVE) {
            pad.setAxes(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y));
            return true;
        }
        return super.onGenericMotionEvent(e);
    }
}
