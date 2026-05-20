package com.yeyupiaoling.androidclient;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * File-based transcription fragment.
 * Allows selecting an audio file from device storage and transcribing it
 * via the FunASR WebSocket service in offline or 2pass mode.
 */
public class FileTranscribeFragment extends Fragment {

    private static final String TAG = "FileTranscribeFragment";

    private Button btnSelectFile;
    private Button btnTranscribe;
    private TextView fileInfo;
    private ProgressBar progressBar;
    private TextView progressText;
    private TextView statusText;
    private TextView speakerName;
    private TextView speakerScore;
    private View speakerInfo;
    private TextView resultText;
    private TextView timestampLabel;
    private TextView timestampText;
    private TextView metaText;
    private Button btnSaveHistory;

    private Uri selectedFileUri;
    private String selectedFileName;
    private long selectedFileSize;
    private byte[] audioBytes;

    private FunAsrWebSocket wsClient;
    private TranscriptionResult lastResult;

    private String serverUrl;
    private String mode;
    private String chunkSize;
    private int chunkInterval;
    private String hotwords;
    private boolean itn;

    private final ActivityResultLauncher<String> filePicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    selectedFileUri = uri;
                    loadFileInfo(uri);
                    loadAudioData(uri);
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_file, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        btnSelectFile = view.findViewById(R.id.btn_select_file);
        btnTranscribe = view.findViewById(R.id.btn_transcribe);
        fileInfo = view.findViewById(R.id.file_info);
        progressBar = view.findViewById(R.id.progress_bar);
        progressText = view.findViewById(R.id.progress_text);
        statusText = view.findViewById(R.id.status_text);
        speakerName = view.findViewById(R.id.speaker_name);
        speakerScore = view.findViewById(R.id.speaker_score);
        speakerInfo = view.findViewById(R.id.speaker_info);
        resultText = view.findViewById(R.id.result_text);
        timestampLabel = view.findViewById(R.id.timestamp_label);
        timestampText = view.findViewById(R.id.timestamp_text);
        metaText = view.findViewById(R.id.meta_text);
        btnSaveHistory = view.findViewById(R.id.btn_save_history);

        btnSelectFile.setOnClickListener(v -> filePicker.launch("audio/*"));
        btnTranscribe.setOnClickListener(v -> startFileTranscription());
        btnSaveHistory.setOnClickListener(v -> {
            if (lastResult != null && getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).addToHistory(lastResult);
                statusText.setText("已保存到历史记录");
            }
        });
    }

    public void updateConfig(String serverUrl, String mode, String chunkSize,
                             int chunkInterval, String hotwords, boolean itn) {
        this.serverUrl = serverUrl;
        this.mode = mode;
        this.chunkSize = chunkSize;
        this.chunkInterval = chunkInterval;
        this.hotwords = hotwords;
        this.itn = itn;
    }

    private void loadFileInfo(Uri uri) {
        ContentResolver resolver = requireContext().getContentResolver();
        Cursor cursor = resolver.query(uri, null, null, null, null);
        if (cursor != null) {
            int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
            int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
            cursor.moveToFirst();
            selectedFileName = nameIndex >= 0 ? cursor.getString(nameIndex) : "unknown";
            selectedFileSize = sizeIndex >= 0 ? cursor.getLong(sizeIndex) : -1;
            cursor.close();

            String sizeStr = selectedFileSize >= 0 ?
                    String.format("%.1f MB", selectedFileSize / (1024.0 * 1024.0)) : "unknown size";
            fileInfo.setText("文件: " + selectedFileName + " (" + sizeStr + ")");
            fileInfo.setVisibility(View.VISIBLE);
            btnTranscribe.setEnabled(true);
        }
    }

    private void loadAudioData(Uri uri) {
        try {
            ContentResolver resolver = requireContext().getContentResolver();
            InputStream is = resolver.openInputStream(uri);
            if (is == null) return;
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            is.close();
            audioBytes = baos.toByteArray();
            Log.d(TAG, "Loaded " + audioBytes.length + " bytes from " + selectedFileName);
        } catch (IOException e) {
            Log.e(TAG, "Error loading file", e);
            statusText.setText("文件加载失败: " + e.getMessage());
        }
    }

    private void startFileTranscription() {
        if (audioBytes == null || serverUrl == null || serverUrl.isEmpty()) return;

        btnTranscribe.setEnabled(false);
        btnSelectFile.setEnabled(false);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setVisibility(View.VISIBLE);
        statusText.setText("正在连接服务器...");
        resultText.setText("");
        speakerInfo.setVisibility(View.GONE);
        timestampLabel.setVisibility(View.GONE);
        timestampText.setVisibility(View.GONE);
        metaText.setText("");
        btnSaveHistory.setVisibility(View.GONE);

        // Use offline or 2pass mode for file transcription
        String actualMode = mode.equals("online") ? "offline" : mode;

        wsClient = new FunAsrWebSocket()
                .setServerUrl(serverUrl)
                .setMode(actualMode)
                .setChunkSize(chunkSize)
                .setChunkInterval(chunkInterval)
                .setWavName(selectedFileName != null ? selectedFileName : "android_file")
                .setHotwords(hotwords)
                .setItn(itn)
                .setCallback(new FunAsrWebSocket.Callback() {
                    @Override
                    public void onConnected() {
                        requireActivity().runOnUiThread(() -> {
                            statusText.setText("正在发送音频...");
                        });
                        // Start streaming the file
                        wsClient.startStreaming();
                        streamFileChunks();
                    }

                    @Override
                    public void onResult(TranscriptionResult r) {
                        requireActivity().runOnUiThread(() -> {
                            if (r.isFinal) {
                                displayResult(r);
                            }
                            // Update progress for interim results
                            int pct = Math.min(progressBar.getProgress() + 10, 90);
                            progressBar.setProgress(pct);
                        });
                    }

                    @Override
                    public void onComplete(TranscriptionResult finalResult) {
                        requireActivity().runOnUiThread(() -> {
                            progressBar.setProgress(100);
                            progressText.setText("转写完成");
                            statusText.setText("完成");
                            btnTranscribe.setEnabled(true);
                            btnSelectFile.setEnabled(true);
                        });
                    }

                    @Override
                    public void onError(String message) {
                        requireActivity().runOnUiThread(() -> {
                            statusText.setText("错误: " + message);
                            btnTranscribe.setEnabled(true);
                            btnSelectFile.setEnabled(true);
                        });
                    }

                    @Override
                    public void onDisconnected(int code, String reason) {
                        requireActivity().runOnUiThread(() -> {
                            progressBar.setVisibility(View.GONE);
                            progressText.setVisibility(View.GONE);
                        });
                    }
                });

        wsClient.connect();
    }

    private void streamFileChunks() {
        new Thread(() -> {
            try {
                int stride = wsClient.getStrideBytes();
                int totalChunks = (audioBytes.length + stride - 1) / stride;
                // Brief wait for config to be sent
                try { Thread.sleep(300); } catch (InterruptedException ignored) {}

                for (int i = 0; i < audioBytes.length; i += stride) {
                    int len = Math.min(stride, audioBytes.length - i);
                    wsClient.sendAudioChunk(audioBytes, i, len);

                    // For 2pass/online, pace at realtime; for offline send faster
                    int sleepMs = mode.equals("offline") ? 1 :
                            (60 * Integer.parseInt(chunkSize.split(",")[1].trim()) / chunkInterval);
                    final int chunk = i / stride + 1;
                    final int total = totalChunks;
                    requireActivity().runOnUiThread(() -> {
                        int pct = chunk * 80 / total;
                        progressBar.setProgress(pct);
                        progressText.setText("发送中: " + chunk + "/" + total + " chunks");
                    });

                    try { Thread.sleep(Math.max(sleepMs, 1)); } catch (InterruptedException ignored) {}
                }

                // Send end-of-speech
                wsClient.sendEndOfSpeech();
            } catch (Exception e) {
                Log.e(TAG, "Stream error", e);
            }
        }).start();
    }

    private void displayResult(TranscriptionResult r) {
        lastResult = r;
        resultText.setText(r.text);
        metaText.setText("模式: " + r.mode + " | 延迟: " + r.latencyMs + "ms\n"
                + "来源: " + (r.wavName != null ? r.wavName : "unknown"));

        // Speaker info
        if (r.spkName != null) {
            speakerName.setText(r.spkName);
            speakerScore.setText("分数: " + String.format("%.3f", r.spkScore));
            speakerInfo.setVisibility(View.VISIBLE);
        }

        // Timestamps
        if (r.timestamp != null && !r.timestamp.equals("[]") && !r.timestamp.equals("null")) {
            timestampLabel.setVisibility(View.VISIBLE);
            timestampText.setVisibility(View.VISIBLE);
            timestampText.setText(r.timestamp);
        }

        // Sentence info
        if (r.sentenceInfo != null && !r.sentenceInfo.equals("[]")) {
            // Append to meta if present
            metaText.append("\n句子信息: " + r.sentenceInfo);
        }

        btnSaveHistory.setVisibility(View.VISIBLE);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (wsClient != null) wsClient.disconnect();
    }
}
