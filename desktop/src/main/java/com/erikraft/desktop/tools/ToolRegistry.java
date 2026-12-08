package com.erikraft.desktop.tools;

import com.erikraft.desktop.tools.crypto.CryptoTools;
import com.erikraft.desktop.tools.dl.DownloadTools;
import com.erikraft.desktop.tools.files.FileTools;
import com.erikraft.desktop.tools.iot.SmartPlugTool;
import com.erikraft.desktop.tools.iot.TuyaPlugTool;
import com.erikraft.desktop.tools.lab.LabTools;
import com.erikraft.desktop.tools.net.HttpTools;
import com.erikraft.desktop.tools.net.NetTools;
import com.erikraft.desktop.tools.sys.SysTools;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Central catalogue of every tool the desktop build exposes. */
public final class ToolRegistry {
    public static final String NETWORK = "Network";
    public static final String DOWNLOADS = "Downloads";
    public static final String FILES = "Files & Data";
    public static final String CRYPTO = "Crypto & Certificates";
    public static final String IOT = "IoT";
    public static final String LAB = "Security Lab";
    public static final String SYSTEM = "System";

    public static final List<String> CATEGORY_ORDER = List.of(
        NETWORK, DOWNLOADS, FILES, CRYPTO, IOT, LAB, SYSTEM);

    private static final List<Tool> TOOLS = new ArrayList<>();

    static {
        TOOLS.addAll(NetTools.all());
        TOOLS.addAll(HttpTools.all());
        TOOLS.addAll(DownloadTools.all());
        TOOLS.addAll(FileTools.all());
        TOOLS.addAll(CryptoTools.all());
        TOOLS.add(SmartPlugTool.INSTANCE);
        TOOLS.add(TuyaPlugTool.INSTANCE);
        TOOLS.addAll(LabTools.all());
        TOOLS.addAll(SysTools.all());
    }

    private ToolRegistry() {}

    public static List<Tool> all() {
        return TOOLS;
    }

    public static Map<String, List<Tool>> byCategory() {
        Map<String, List<Tool>> map = new LinkedHashMap<>();
        for (String category : CATEGORY_ORDER) {
            map.put(category, new ArrayList<>());
        }
        for (Tool tool : TOOLS) {
            map.computeIfAbsent(tool.category(), k -> new ArrayList<>()).add(tool);
        }
        return map;
    }
}
