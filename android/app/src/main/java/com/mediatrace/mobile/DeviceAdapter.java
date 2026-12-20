package com.mediatrace.mobile;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** DLNA 设备列表适配器（对应 popup.js 的 renderDevices / renderConnectedDevices）。 */
public class DeviceAdapter extends BaseAdapter {
    public interface Listener {
        void onSelect(DlnaDevice device);
        void onRemove(DlnaDevice device);
    }

    private final LayoutInflater inflater;
    private final List<DlnaDevice> devices = new ArrayList<>();
    private final Set<String> connectedIds = new HashSet<>();
    private final Listener listener;
    private String selectedId;

    public DeviceAdapter(Context context, Listener listener) {
        this.inflater = LayoutInflater.from(context);
        this.listener = listener;
    }

    public void setState(List<DlnaDevice> newDevices, String newSelectedId, Set<String> newConnectedIds) {
        devices.clear();
        if (newDevices != null) devices.addAll(newDevices);
        selectedId = newSelectedId;
        connectedIds.clear();
        if (newConnectedIds != null) connectedIds.addAll(newConnectedIds);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return devices.size(); }

    @Override public DlnaDevice getItem(int position) { return devices.get(position); }

    @Override public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView;
        if (row == null) row = inflater.inflate(R.layout.item_device, parent, false);
        final DlnaDevice device = getItem(position);
        TextView name = (TextView) row.findViewById(R.id.device_name);
        TextView host = (TextView) row.findViewById(R.id.device_host);
        TextView remove = (TextView) row.findViewById(R.id.btn_remove_device);

        boolean selected = device.id != null && device.id.equals(selectedId);
        name.setText(device.name == null || device.name.isEmpty() ? "DLNA 设备" : device.name);
        String suffix = "";
        if (selected) suffix += " · 已选择";
        if (connectedIds.contains(device.id)) suffix += " · 已投屏过";
        if (device.manual) suffix += " · 手动";
        host.setText((device.host == null || device.host.isEmpty() ? "" : device.host) + suffix);
        name.setTextColor(selected ? Color.parseColor("#007AFF") : Color.parseColor("#111111"));
        row.setBackgroundColor(selected ? Color.parseColor("#EAF4FF") : Color.TRANSPARENT);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listener.onSelect(device); }
        });
        remove.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listener.onRemove(device); }
        });
        return row;
    }
}
