package com.yeyupiaoling.androidclient;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * History fragment showing past transcription results in a list.
 * Each item shows a summary; tap to expand for full details.
 */
public class HistoryFragment extends Fragment {

    private RecyclerView historyRecycler;
    private TextView emptyText;
    private Button btnClear;
    private HistoryAdapter adapter;
    private final List<TranscriptionResult> history = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_history, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        historyRecycler = view.findViewById(R.id.history_recycler);
        emptyText = view.findViewById(R.id.empty_text);
        btnClear = view.findViewById(R.id.btn_clear_history);

        adapter = new HistoryAdapter(history);
        historyRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        historyRecycler.setAdapter(adapter);

        btnClear.setOnClickListener(v -> {
            history.clear();
            adapter.notifyDataSetChanged();
            updateEmptyState();
        });

        updateEmptyState();
    }

    public void addResult(TranscriptionResult result) {
        history.add(0, result); // newest first
        adapter.notifyItemInserted(0);
        updateEmptyState();
    }

    private void updateEmptyState() {
        if (history.isEmpty()) {
            emptyText.setVisibility(View.VISIBLE);
            historyRecycler.setVisibility(View.GONE);
        } else {
            emptyText.setVisibility(View.GONE);
            historyRecycler.setVisibility(View.VISIBLE);
        }
    }

    /** Simple RecyclerView adapter for transcription history. */
    private static class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {

        private final List<TranscriptionResult> items;

        HistoryAdapter(List<TranscriptionResult> items) { this.items = items; }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            TextView tv = new TextView(parent.getContext());
            tv.setPadding(24, 16, 24, 16);
            tv.setTextSize(14);
            tv.setTextColor(0xFF333333);
            tv.setBackgroundResource(android.R.drawable.list_selector_background);
            tv.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new ViewHolder(tv);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            TranscriptionResult r = items.get(position);
            holder.textView.setText(r.getSummary());
            holder.textView.setOnClickListener(v -> {
                // Toggle between summary and detail
                CharSequence current = holder.textView.getText();
                String summary = r.getSummary();
                if (current.equals(summary)) {
                    holder.textView.setText(r.getDetail());
                    holder.textView.setTextSize(13);
                    holder.textView.setTextColor(0xFF555555);
                } else {
                    holder.textView.setText(summary);
                    holder.textView.setTextSize(14);
                    holder.textView.setTextColor(0xFF333333);
                }
            });
        }

        @Override
        public int getItemCount() { return items.size(); }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView textView;
            ViewHolder(TextView v) {
                super(v);
                textView = v;
            }
        }
    }
}
