package com.yeyupiaoling.androidclient;

import android.Manifest;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.Fragment;

/**
 * Push-to-talk real-time ASR fragment.
 * Press-and-hold to record, release to finalize.
 * Shows waveform visualization, interim results (grey), and final results (black).
 */
public class RealtimeFragment extends Fragment {

    private static final String TAG = "RealtimeFragment";
    private static final int SAMPLE_RATE = 16000;
    private static final int CHANNEL = AudioFormat.CHANNEL_IN_MONO;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;
    private static final int SEND_SIZE = 1920;

    private TextView modeBadge;
    private TextView latencyText;
    private TextView connectionStatus;
    private AudioView audioView;
    private TextView resultText;
    private Button recordBtn;

    private AudioRecord audioRecord;
    private boolean isRecording = false;
    private FunAsrWebSocket wsClient;
    private String allAsrText = "";
    private String asrText = "";

    private String serverUrl;
    private String mode;
    private String chunkSize;
    private int chunkInterval;
    private String hotwords;
    private boolean itn;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_realtime, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        modeBadge = view.findViewById(R.id.mode_badge);
        latencyText = view.findViewById(R.id.latency_text);
        connectionStatus = view.findViewById(R.id.connection_status);
        audioView = view.findViewById(R.id.audioView);
        audioView.setStyle(AudioView.ShowStyle.STYLE_HOLLOW_LUMP, AudioView.ShowStyle.STYLE_NOTHING);
        resultText = view.findViewById(R.id.result_text);
        recordBtn = view.findViewById(R.id.record_button);

        recordBtn.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                startRealtimeAsr();
            } else if (event.getAction() == MotionEvent.ACTION_UP) {
                stopRealtimeAsr();
            }
            return true;
        });
    }

    /** Must be called from MainActivity to pass shared config. */
    public void updateConfig(String serverUrl, String mode, String chunkSize,
                             int chunkInterval, String hotwords, boolean itn) {
        this.serverUrl = serverUrl;
        this.mode = mode;
        this.chunkSize = chunkSize;
        this.chunkInterval = chunkInterval;
        this.hotwords = hotwords;
        this.itn = itn;
        modeBadge.setText(mode);
    }

    private void startRealtimeAsr() {
        if (serverUrl == null || serverUrl.isEmpty()) return;

        // Request permission
        if (ActivityCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }

        isRecording = true;
        allAsrText = "";
        asrText = "";
        resultText.setText("");
        latencyText.setText("");
        connectionStatus.setText("连接中...");
        recordBtn.setText("录音中...");
        recordBtn.setBackgroundTintList(ColorStateList.valueOf(0xFFEF5350));
        audioView.setVisibility(View.VISIBLE);

        // Build WebSocket client
        wsClient = new FunAsrWebSocket()
                .setServerUrl(serverUrl)
                .setMode(mode)
                .setChunkSize(chunkSize)
                .setChunkInterval(chunkInterval)
                .setWavName("android_realtime")
                .setHotwords(hotwords)
                .setItn(itn)
                .setCallback(new FunAsrWebSocket.Callback() {
                    @Override
                    public void onConnected() {
                        requireActivity().runOnUiThread(() -> {
                            connectionStatus.setText("已连接");
                            connectionStatus.setTextColor(0xFF43A047);
                        });
                    }

                    @Override
                    public void onResult(TranscriptionResult r) {
                        requireActivity().runOnUiThread(() -> {
                            if (r.mode != null && r.mode.contains("offline")) {
                                // 2pass-offline: replace with corrected text
                                allAsrText = r.text;
                                asrText = "";
                            } else {
                                // Online/2pass-online: show interim
                                asrText = r.text;
                            }
                            resultText.setText(allAsrText + asrText);
                            if (r.latencyMs > 0) {
                                latencyText.setText("延迟: " + r.latencyMs + "ms");
                            }
                        });
                    }

                    @Override
                    public void onComplete(TranscriptionResult finalResult) {
                        requireActivity().runOnUiThread(() -> {
                            connectionStatus.setText("完成");
                            connectionStatus.setTextColor(0xFF888888);
                            // Save to history
                            if (getActivity() instanceof MainActivity) {
                                ((MainActivity) getActivity()).addToHistory(finalResult);
                            }
                        });
                    }

                    @Override
                    public void onError(String message) {
                        requireActivity().runOnUiThread(() -> {
                            connectionStatus.setText("错误: " + message);
                            connectionStatus.setTextColor(0xFFEF5350);
                        });
                    }

                    @Override
                    public void onDisconnected(int code, String reason) {
                        requireActivity().runOnUiThread(() -> {
                            connectionStatus.setText("已断开");
                            connectionStatus.setTextColor(0xFF888888);
                        });
                    }
                });

        wsClient.connect();

        // Start recording thread
        new Thread(this::recordAndStream).start();
    }

    private void recordAndStream() {
        try {
            int bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, AUDIO_FORMAT);
            audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE, CHANNEL, AUDIO_FORMAT,
                    Math.max(bufferSize, SEND_SIZE));

            // Wait briefly for WebSocket to connect, then send config
            try { Thread.sleep(300); } catch (InterruptedException ignored) {}
            if (wsClient != null && wsClient.isConnected()) {
                wsClient.startStreaming();
            }

            audioRecord.startRecording();
            byte[] buffer = new byte[SEND_SIZE];
            while (isRecording) {
                int readSize = audioRecord.read(buffer, 0, SEND_SIZE);
                if (readSize > 0 && wsClient != null && wsClient.isConnected()) {
                    wsClient.sendAudioChunk(buffer, readSize);
                    audioView.post(() -> audioView.setWaveData(buffer));
                }
            }

            // Send end-of-speech
            if (wsClient != null) {
                wsClient.sendEndOfSpeech();
                // Keep connection alive briefly for final offline result
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
                wsClient.disconnect();
            }
        } catch (Exception e) {
            Log.e(TAG, "Record error", e);
        } finally {
            if (audioRecord != null) {
                audioRecord.stop();
                audioRecord.release();
                audioRecord = null;
            }
        }
    }

    private void stopRealtimeAsr() {
        isRecording = false;
        recordBtn.setText("按住录音");
        recordBtn.setBackgroundTintList(ColorStateList.valueOf(0xFF1E88E5));
        audioView.setVisibility(View.GONE);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        isRecording = false;
        if (wsClient != null) wsClient.disconnect();
        if (audioRecord != null) {
            audioRecord.release();
            audioRecord = null;
        }
    }
}
