package com.yeyupiaoling.androidclient;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * Reusable FunASR WebSocket client that handles the full protocol:
 * - Sends initial config JSON
 * - Streams PCM audio chunks
 * - Parses server responses into TranscriptionResult objects
 * - Notifies caller via callback interface
 */
public class FunAsrWebSocket {

    public static final String TAG = "FunAsrWebSocket";

    // Config parameters
    private String serverUrl;
    private String mode = "2pass";
    private String chunkSize = "5,10,5";
    private int chunkInterval = 10;
    private int encoderChunkLookBack = 4;
    private int decoderChunkLookBack = 0;
    private String wavName = "default";
    private int audioSampleRate = 16000;
    private String hotwords = "";
    private boolean itn = true;

    // State
    private WebSocket webSocket;
    private OkHttpClient client;
    private Callback callback;
    private long firstAudioSendTime = 0;
    private long firstResultTime = 0;
    private boolean connected = false;

    /** Callback interface for ASR results. */
    public interface Callback {
        /** Called when WebSocket connects successfully. */
        void onConnected();
        /** Called when a new partial or final result arrives. */
        void onResult(TranscriptionResult result);
        /** Called with final offline result and aggregate timing. */
        void onComplete(TranscriptionResult finalResult);
        /** Called on connection error. */
        void onError(String message);
        /** Called when connection closes. */
        void onDisconnected(int code, String reason);
    }

    public FunAsrWebSocket() {
    }

    // --- Configuration setters (builder pattern) ---

    public FunAsrWebSocket setServerUrl(String url) { this.serverUrl = url; return this; }
    public FunAsrWebSocket setMode(String mode) { this.mode = mode; return this; }
    public FunAsrWebSocket setChunkSize(String chunkSize) { this.chunkSize = chunkSize; return this; }
    public FunAsrWebSocket setChunkInterval(int interval) { this.chunkInterval = interval; return this; }
    public FunAsrWebSocket setWavName(String name) { this.wavName = name; return this; }
    public FunAsrWebSocket setAudioSampleRate(int rate) { this.audioSampleRate = rate; return this; }
    public FunAsrWebSocket setHotwords(String words) { this.hotwords = words; return this; }
    public FunAsrWebSocket setItn(boolean itn) { this.itn = itn; return this; }
    public FunAsrWebSocket setCallback(Callback cb) { this.callback = cb; return this; }

    /**
     * Build the initial config JSON message.
     * Matches the server protocol: mode, chunk_size, chunk_interval,
     * wav_name, is_speaking, hotwords, itn.
     */
    public String buildConfigMessage() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("mode", mode);

            // Parse chunk_size string "a,b,c" into JSON array
            String[] parts = chunkSize.split(",");
            JSONArray chunkArr = new JSONArray();
            for (String p : parts) chunkArr.put(Integer.valueOf(p.trim()));
            obj.put("chunk_size", chunkArr);

            obj.put("chunk_interval", chunkInterval);
            obj.put("encoder_chunk_look_back", encoderChunkLookBack);
            obj.put("decoder_chunk_look_back", decoderChunkLookBack);
            obj.put("wav_name", wavName);
            obj.put("wav_format", "pcm");
            obj.put("audio_fs", audioSampleRate);
            obj.put("is_speaking", true);
            obj.put("itn", itn);

            // Hotwords: if non-empty, send as JSON object string
            if (hotwords != null && !hotwords.isEmpty()) {
                obj.put("hotwords", hotwords);
            }

            return obj.toString();
        } catch (Exception e) {
            Log.e(TAG, "Error building config message", e);
            return "{}";
        }
    }

    /**
     * Connect to the WebSocket server.
     */
    public void connect() {
        if (client == null) {
            client = new OkHttpClient.Builder()
                    .sslSocketFactory(SSLSocketClient.getSSLSocketFactory(), SSLSocketClient.getX509TrustManager())
                    .hostnameVerifier(SSLSocketClient.getHostnameVerifier())
                    .readTimeout(0, TimeUnit.MILLISECONDS)
                    .build();
        }

        Request request = new Request.Builder().url(serverUrl).build();

        webSocket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                Log.d(TAG, "WebSocket connected");
                connected = true;
                if (callback != null) callback.onConnected();
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                Log.d(TAG, "Received: " + text);
                TranscriptionResult result = parseResult(text);
                if (result != null) {
                    // Compute latency
                    if (firstResultTime == 0 && firstAudioSendTime > 0) {
                        firstResultTime = System.currentTimeMillis();
                    }
                    if (firstAudioSendTime > 0) {
                        result.latencyMs = result.timestampMs - firstAudioSendTime;
                    }

                    if (callback != null) {
                        callback.onResult(result);
                        if (result.isFinal) {
                            callback.onComplete(result);
                        }
                    }
                }
            }

            @Override
            public void onClosing(WebSocket webSocket, int code, String reason) {
                Log.d(TAG, "WebSocket closing: " + code + " " + reason);
                connected = false;
                if (callback != null) callback.onDisconnected(code, reason);
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                Log.d(TAG, "WebSocket closed: " + code + " " + reason);
                connected = false;
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                Log.e(TAG, "WebSocket failure", t);
                connected = false;
                if (callback != null) callback.onError(t.getMessage());
            }
        });
    }

    /**
     * Send the initial config message and start streaming.
     */
    public void startStreaming() {
        firstAudioSendTime = 0;
        firstResultTime = 0;
        String config = buildConfigMessage();
        Log.d(TAG, "Sending config: " + config);
        webSocket.send(config);
    }

    /**
     * Send a PCM audio chunk over WebSocket as binary frame.
     */
    public void sendAudioChunk(byte[] audioData, int length) {
        if (webSocket == null || !connected) return;
        if (firstAudioSendTime == 0) {
            firstAudioSendTime = System.currentTimeMillis();
        }
        byte[] data = (length == audioData.length) ? audioData :
                java.util.Arrays.copyOf(audioData, length);
        webSocket.send(ByteString.of(data));
    }

    /**
     * Send a PCM audio chunk from a buffer with explicit offset and length.
     */
    public void sendAudioChunk(byte[] buf, int offset, int length) {
        if (webSocket == null || !connected) return;
        if (firstAudioSendTime == 0) {
            firstAudioSendTime = System.currentTimeMillis();
        }
        byte[] data = new byte[length];
        System.arraycopy(buf, offset, data, 0, length);
        webSocket.send(ByteString.of(data));
    }

    /**
     * Send end-of-speech signal to trigger the offline ASR pass.
     */
    public void sendEndOfSpeech() {
        if (webSocket == null || !connected) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("is_speaking", false);
            Log.d(TAG, "Sending end-of-speech: " + obj.toString());
            webSocket.send(obj.toString());
        } catch (Exception e) {
            Log.e(TAG, "Error sending end-of-speech", e);
        }
    }

    /**
     * Close the WebSocket connection.
     */
    public void disconnect() {
        if (webSocket != null) {
            webSocket.close(1000, "Client disconnect");
            webSocket = null;
        }
        connected = false;
    }

    public boolean isConnected() {
        return connected;
    }

    /**
     * Compute stride size in bytes: 60 * chunkSize[1] / chunkInterval / 1000 * sampleRate * 2
     */
    public int getStrideBytes() {
        try {
            String[] parts = chunkSize.split(",");
            int chunkMs = Integer.parseInt(parts[1].trim());
            return (int)(60L * chunkMs * audioSampleRate * 2 / chunkInterval / 1000);
        } catch (Exception e) {
            return 1920; // default: 60*10*16000*2/10/1000 = 1920
        }
    }

    // --- Internal JSON parsing using org.json (available without Gson) ---

    private TranscriptionResult parseResult(String jsonText) {
        try {
            JSONObject json = new JSONObject(jsonText);
            TranscriptionResult r = new TranscriptionResult();
            r.mode = json.optString("mode", null);
            r.text = json.optString("text", "");
            r.wavName = json.optString("wav_name", null);
            r.isFinal = json.optBoolean("is_final", false);
            r.spkName = json.optString("spk_name", null);
            r.spkScore = json.optDouble("spk_score", 0.0);

            // Capture raw arrays as strings for display
            if (json.has("timestamp")) r.timestamp = json.get("timestamp").toString();
            if (json.has("sentence_info")) r.sentenceInfo = json.get("sentence_info").toString();
            if (json.has("punc_array")) r.puncArray = json.get("punc_array").toString();

            return r;
        } catch (Exception e) {
            Log.e(TAG, "Error parsing result JSON: " + jsonText, e);
            return null;
        }
    }
}
