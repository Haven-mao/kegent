package com.haven.kegent.route;

import com.haven.kegent.core.RunRoute;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Configurable Valhalla endpoint. No Keep credentials or account information is sent. */
public final class WalkingRoutePlanner {
    public static final String DEFAULT_ENDPOINT = "https://valhalla1.openstreetmap.de/route";
    private volatile HttpURLConnection connection;
    private long lastRequest;
    public void cancel() { HttpURLConnection active = connection; if (active != null) active.disconnect(); }
    public List<RunRoute.Point> route(String endpoint, RunRoute.Point a, RunRoute.Point b) throws Exception {
        List<List<RunRoute.Point>> legs = routeBatch(endpoint, java.util.Arrays.asList(a, b));
        if (legs.isEmpty()) throw new IOException("路线服务没有返回有效轨迹");
        return legs.get(0);
    }

    /** Plans a contiguous chain of waypoints in a single HTTP request (much faster and gap-free). */
    public List<List<RunRoute.Point>> routeBatch(String endpoint, List<RunRoute.Point> waypoints) throws Exception {
        validateEndpoint(endpoint);
        if (waypoints.size() < 2) throw new IOException("至少需要两个选点");
        for (int i = 1; i < waypoints.size(); i++) {
            double d = RunRoute.distance(waypoints.get(i - 1), waypoints.get(i));
            if (d < 1) throw new IOException("两个选点过近，请移动或删除其中一个");
            if (d > 100000) throw new IOException("单个步行路段不能超过 100 公里");
        }
        long delay = 300 - (System.currentTimeMillis() - lastRequest);
        if (delay > 0) Thread.sleep(delay);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        JSONArray locations = new JSONArray();
        for (RunRoute.Point p : waypoints) {
            locations.put(new JSONObject().put("lat", p.latitude).put("lon", p.longitude));
        }
        JSONObject payload = new JSONObject().put("locations", locations)
                .put("costing", "pedestrian").put("units", "kilometers")
                .put("directions_options", new JSONObject().put("directions_type", "none"));
        String url = endpoint + (endpoint.contains("?") ? "&" : "?") + "json="
                + URLEncoder.encode(payload.toString(), "UTF-8");
        HttpURLConnection request = (HttpURLConnection) new URL(url).openConnection();
        connection = request; lastRequest = System.currentTimeMillis();
        try {
            request.setConnectTimeout(5000); request.setReadTimeout(8000);
            request.setRequestProperty("User-Agent", "kegent/1.4 (Android route editor)");
            request.setRequestProperty("Accept", "application/json");
            int status = request.getResponseCode();
            if (status == 429) throw new IOException("路线服务繁忙，可稍后重试或在保存时将未规划路段转为手绘");
            if (status != 200) throw new IOException("步行规划失败（HTTP " + status + "），可重试或在保存时将未规划路段转为手绘");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream input = request.getInputStream()) {
                byte[] buffer = new byte[8192]; int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    if (out.size() + read > 4 * 1024 * 1024) throw new IOException("路线响应过大");
                    out.write(buffer, 0, read);
                }
            }
            List<List<RunRoute.Point>> legs = parseLegs(new JSONObject(out.toString("UTF-8")));
            if (legs.size() != waypoints.size() - 1)
                throw new IOException("路线服务返回的路段数量与选点不符，请重新规划");
            return legs;
        } finally { request.disconnect(); if (connection == request) connection = null; }
    }
    public static void validateEndpoint(String endpoint) throws Exception {
        URL url = new URL(endpoint);
        if (!"https".equals(url.getProtocol()) || url.getHost().isEmpty() || url.getUserInfo() != null || url.getRef() != null)
            throw new IllegalArgumentException("请填写 HTTPS 的 Valhalla /route 接口地址");
    }
    public static List<List<RunRoute.Point>> parseLegs(JSONObject response) throws Exception {
        JSONObject trip = response.optJSONObject("trip");
        if (trip == null || trip.optInt("status", 0) != 0)
            throw new IOException("该区域没有可用步行路线，请调整选点或将未规划路段转为手绘");
        JSONArray legs = trip.getJSONArray("legs");
        List<List<RunRoute.Point>> allLegs = new ArrayList<>();
        int totalPoints = 0;
        for (int i = 0; i < legs.length(); i++) {
            List<RunRoute.Point> legPoints = new ArrayList<>();
            for (RunRoute.Point p : decodePolyline6(legs.getJSONObject(i).getString("shape"))) {
                if (legPoints.isEmpty() || RunRoute.distance(legPoints.get(legPoints.size() - 1), p) > .05) {
                    legPoints.add(p);
                    totalPoints++;
                }
                if (totalPoints > 50000) throw new IOException("规划结果超过 50,000 个点");
            }
            if (legPoints.size() < 2) throw new IOException("路线服务没有返回有效轨迹");
            allLegs.add(legPoints);
        }
        return allLegs;
    }

    public static List<RunRoute.Point> parse(JSONObject response) throws Exception {
        List<RunRoute.Point> result = new ArrayList<>();
        for (List<RunRoute.Point> leg : parseLegs(response)) {
            for (RunRoute.Point p : leg) {
                if (result.isEmpty() || RunRoute.distance(result.get(result.size() - 1), p) > .05) result.add(p);
            }
        }
        if (result.size() < 2) throw new IOException("路线服务没有返回有效轨迹");
        return result;
    }
    public static List<RunRoute.Point> decodePolyline6(String encoded) throws IOException {
        List<RunRoute.Point> result = new ArrayList<>();
        int[] index = {0}; long lat = 0, lon = 0;
        while (index[0] < encoded.length()) {
            lat += value(encoded, index); lon += value(encoded, index);
            try { result.add(new RunRoute.Point(lat / 1e6, lon / 1e6)); }
            catch (IllegalArgumentException e) { throw new IOException("路线服务返回了无效坐标", e); }
            if (result.size() > 50000) throw new IOException("路线点数过多");
        }
        return result;
    }
    private static long value(String s, int[] index) throws IOException {
        long value = 0; int shift = 0, part;
        do {
            if (index[0] >= s.length() || shift > 30) throw new IOException("轨迹编码不完整");
            part = s.charAt(index[0]++) - 63;
            if (part < 0 || part > 63) throw new IOException("轨迹编码无效");
            value |= (long) (part & 31) << shift; shift += 5;
        } while (part >= 32);
        return (value & 1) != 0 ? ~(value >> 1) : value >> 1;
    }
    public static String key(String endpoint, RunRoute.Point a, RunRoute.Point b) {
        return endpoint + "|" + a.latitude + "," + a.longitude + "|" + b.latitude + "," + b.longitude;
    }
}
