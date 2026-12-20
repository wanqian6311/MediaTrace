package com.mediatrace.mobile;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 媒体列表适配器（对应 popup.js 的 render）。 */
public class MediaAdapter extends BaseAdapter {
    public interface Listener {
        void onCast(MediaItem item, TextView button);
        void onCopy(MediaItem item, TextView button);
    }

    private final LayoutInflater inflater;
    private final List<MediaItem> items = new ArrayList<>();
    private final Listener listener;

    public MediaAdapter(Context context, Listener listener) {
        this.inflater = LayoutInflater.from(context);
        this.listener = listener;
    }

    public void setItems(List<MediaItem> newItems) {
        items.clear();
        if (newItems != null) items.addAll(newItems);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return items.size(); }

    @Override public MediaItem getItem(int position) { return items.get(position); }

    @Override public long getItemId(int position) { return position; }

    private static int badgeColor(String kind) {
        if ("m3u8".equals(kind)) return Color.parseColor("#FF8A00");
        if ("mp4".equals(kind)) return Color.parseColor("#007AFF");
        if ("flv".equals(kind)) return Color.parseColor("#FF3B30");
        if ("m4s".equals(kind)) return Color.parseColor("#AF52DE");
        if ("stream".equals(kind)) return Color.parseColor("#5856D6");
        if ("youtube".equals(kind)) return Color.parseColor("#FF2D55");
        return Color.parseColor("#8E8E93");
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView;
        if (row == null) row = inflater.inflate(R.layout.item_media, parent, false);
        final MediaItem item = getItem(position);

        TextView badge = (TextView) row.findViewById(R.id.badge);
        TextView meta = (TextView) row.findViewById(R.id.meta);
        TextView domain = (TextView) row.findViewById(R.id.domain);
        TextView url = (TextView) row.findViewById(R.id.url);
        TextView status = (TextView) row.findViewById(R.id.status);
        TextView castButton = (TextView) row.findViewById(R.id.btn_cast);
        TextView copyButton = (TextView) row.findViewById(R.id.btn_copy);

        badge.setText(item.kind == null ? "MEDIA" : item.kind.toUpperCase());
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(row, 5));
        background.setColor(badgeColor(item.kind));
        badge.setBackground(background);
        meta.setText(item.durationLabel());
        domain.setText(item.domain);
        url.setText(item.url);
        status.setText(item.statusText());

        castButton.setText("投屏");
        castButton.setEnabled(true);
        castButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listener.onCast(item, castButton); }
        });
        copyButton.setText("复制地址");
        copyButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listener.onCopy(item, copyButton); }
        });
        return row;
    }

    private static float dp(View view, float value) {
        return value * view.getResources().getDisplayMetrics().density;
    }
}
