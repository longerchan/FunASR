package com.yeyupiaoling.androidclient;

import java.util.List;
import java.util.Map;

/**
 * Structured representation of a FunASR WebSocket server response.
 * Holds all fields the server may return, parsed from JSON.
 */
public class TranscriptionResult {

    public String mode;           // "online", "offline", "2pass-online", "2pass-offline"
    public String text;           // Recognized text (partial or final)
    public String wavName;        // Audio source identifier
    public boolean isFinal;       // Whether this is a final (offline-pass) result

    // Speaker verification fields
    public String spkName;        // Speaker name from speaker DB, or "unknown"
    public double spkScore;       // Cosine similarity score (0.0-1.0)

    // Timestamp fields (available only for some models)
    public String timestamp;      // Raw timestamp JSON string or null

    // Sentence-level info
    public String sentenceInfo;   // Raw sentence_info JSON string or null

    // Punctuation array
    public String puncArray;      // Raw punc_array JSON string or null

    // Metadata
    public long latencyMs;        // Millis from first audio send to this result
    public long timestampMs;      // When this result was received (System.currentTimeMillis())

    public TranscriptionResult() {
        this.timestampMs = System.currentTimeMillis();
    }

    /** Human-readable summary line for history display. */
    public String getSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("[").append(mode != null ? mode : "unknown").append("] ");
        if (text != null && !text.isEmpty()) {
            sb.append(text.length() > 80 ? text.substring(0, 80) + "..." : text);
        } else {
            sb.append("(empty)");
        }
        if (spkName != null && !spkName.equals("unknown")) {
            sb.append(" | speaker: ").append(spkName);
        }
        return sb.toString();
    }

    /** Full detail for expanded view. */
    public String getDetail() {
        StringBuilder sb = new StringBuilder();
        sb.append("Mode: ").append(mode).append("\n");
        sb.append("Final: ").append(isFinal).append("\n");
        sb.append("Text: ").append(text != null ? text : "(none)").append("\n");
        if (spkName != null) {
            sb.append("Speaker: ").append(spkName)
              .append(" (score: ").append(String.format("%.3f", spkScore)).append(")\n");
        }
        if (wavName != null) {
            sb.append("Wav: ").append(wavName).append("\n");
        }
        if (latencyMs > 0) {
            sb.append("Latency: ").append(latencyMs).append(" ms\n");
        }
        return sb.toString();
    }
}
