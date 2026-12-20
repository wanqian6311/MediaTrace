package com.mediatrace.mobile;

/** DLNA/UPnP MediaRenderer 设备。 */
public class DlnaDevice {
    public String id = "";
    public String name = "";
    public String location = "";
    public String controlURL = "";
    public String host = "";
    public boolean manual = false;

    public DlnaDevice copy() {
        DlnaDevice device = new DlnaDevice();
        device.id = id;
        device.name = name;
        device.location = location;
        device.controlURL = controlURL;
        device.host = host;
        device.manual = manual;
        return device;
    }
}
