package com.denizafer.ekonomi;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private WebView web;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer rec;
    private boolean wantListen = false;
    private boolean speaking = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private static final int REQ_MIC = 7;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Bridge(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");

        tts = new TextToSpeech(this, st -> {
            if (st == TextToSpeech.SUCCESS) {
                tts.setLanguage(Locale.US);
                tts.setSpeechRate(0.85f);
                ttsReady = true;
            }
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onDone(String id) { ui.post(() -> afterSpeak(id)); }
            @Override public void onError(String id) { ui.post(() -> afterSpeak(id)); }
        });
    }

    private void afterSpeak(String id) {
        speaking = false;
        js("window.onTtsDone && window.onTtsDone('" + id + "')");
        if (wantListen) ui.postDelayed(this::startRec, 250);
    }

    private void js(String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    private static String q(String t) {
        return "'" + t.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'";
    }

    // ---------- speech recognition ----------
    private void startRec() {
        if (!wantListen || speaking) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            wantListen = false;
            js("window.onMicState && window.onMicState(false,'yok')");
            return;
        }
        if (rec == null) {
            rec = SpeechRecognizer.createSpeechRecognizer(this);
            rec.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] bb) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onError(int e) { ui.postDelayed(MainActivity.this::startRec, 300); }
                @Override public void onResults(Bundle r) {
                    send(r, true);
                    ui.postDelayed(MainActivity.this::startRec, 150);
                }
                @Override public void onPartialResults(Bundle r) { send(r, false); }
                @Override public void onEvent(int t, Bundle p) {}
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try { rec.cancel(); rec.startListening(i); } catch (Exception ignored) {}
    }

    private void send(Bundle r, boolean fin) {
        ArrayList<String> l = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (l == null || l.isEmpty()) return;
        String all = l.get(0);
        js("window.onSpeech && window.onSpeech(" + q(all) + "," + fin + ")");
    }

    private void stopRec() {
        wantListen = false;
        if (rec != null) { try { rec.cancel(); } catch (Exception ignored) {} }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] g) {
        super.onRequestPermissionsResult(code, p, g);
        if (code == REQ_MIC) {
            boolean ok = g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED;
            wantListen = ok;
            js("window.onMicState && window.onMicState(" + ok + "," + (ok ? "''" : "'izin'") + ")");
            if (ok) startRec();
        }
    }

    class Bridge {
        @JavascriptInterface public boolean isApp() { return true; }

        @JavascriptInterface public void speak(String text, String id) {
            ui.post(() -> {
                if (!ttsReady) { afterSpeak(id); return; }
                speaking = true;
                if (rec != null) { try { rec.cancel(); } catch (Exception ignored) {} }
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
            });
        }

        @JavascriptInterface public void listen(boolean on) {
            ui.post(() -> {
                if (!on) { stopRec(); js("window.onMicState && window.onMicState(false,'')"); return; }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                    return;
                }
                wantListen = true;
                js("window.onMicState && window.onMicState(true,'')");
                startRec();
            });
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (rec != null) { try { rec.cancel(); } catch (Exception ignored) {} }
    }

    @Override protected void onResume() {
        super.onResume();
        if (wantListen) ui.postDelayed(this::startRec, 300);
    }

    @Override protected void onDestroy() {
        if (rec != null) rec.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
