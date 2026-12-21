package com.example.bandnav;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class MainActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 501;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private EditText destinationInput;
    private TextView statusText;
    private TextView summaryText;
    private WebView mapView;
    private String pendingMapJavascript;
    private boolean mapLoaded = false;
    private Button startButton;
    private Button gpsTestButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildInterface();
        requestNeededPermissions();
    }

    private void buildInterface() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF8FAFC);
        root.setPadding(dp(14), dp(12), dp(14), dp(8));

        TextView heading = new TextView(this);
        heading.setText("BandNav");
        heading.setTextSize(25);
        heading.setTextColor(0xFF0F172A);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Dẫn đường trên điện thoại • Báo rẽ trên Huawei Band 6");
        subtitle.setTextSize(12);
        subtitle.setTextColor(0xFF64748B);
        subtitle.setPadding(0, dp(2), 0, dp(10));
        root.addView(subtitle);

        destinationInput = new EditText(this);
        destinationInput.setSingleLine(true);
        destinationInput.setTextSize(15);
        destinationInput.setHint("Nhập địa điểm muốn đến");
        destinationInput.setPadding(dp(12), 0, dp(12), 0);
        destinationInput.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF2563EB));
        root.addView(destinationInput, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, dp(6));
        startButton = new Button(this);
        startButton.setText("Bắt đầu chỉ đường");
        startButton.setAllCaps(false);
        actions.addView(startButton, new LinearLayout.LayoutParams(0, dp(48), 1f));

        Button stopButton = new Button(this);
        stopButton.setText("Dừng");
        stopButton.setAllCaps(false);
        actions.addView(stopButton, new LinearLayout.LayoutParams(dp(90), dp(48)));
        root.addView(actions);

        gpsTestButton = new Button(this);
        gpsTestButton.setText("Kiểm tra GPS của điện thoại");
        gpsTestButton.setAllCaps(false);
        root.addView(gpsTestButton, new LinearLayout.LayoutParams(-1, dp(42)));

        summaryText = new TextView(this);
        summaryText.setText("Chưa có tuyến đường. Vị trí bắt đầu lấy từ GPS của điện thoại.");
        summaryText.setTextSize(13);
        summaryText.setTextColor(0xFF334155);
        summaryText.setPadding(dp(2), dp(4), dp(2), dp(7));
        root.addView(summaryText);

        mapView = new WebView(this);
        WebSettings settings = mapView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        mapView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                mapLoaded = true;
                if (pendingMapJavascript != null) {
                    view.evaluateJavascript(pendingMapJavascript, null);
                    pendingMapJavascript = null;
                }
            }
        });
        mapView.loadUrl("file:///android_asset/map.html");
        LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        mapParams.setMargins(0, dp(2), 0, dp(5));
        root.addView(mapView, mapParams);

        statusText = new TextView(this);
        statusText.setText("Sẵn sàng. Cần Internet và quyền vị trí.");
        statusText.setTextSize(12);
        statusText.setTextColor(0xFF64748B);
        statusText.setGravity(Gravity.CENTER_VERTICAL);
        statusText.setPadding(0, dp(3), 0, dp(3));
        root.addView(statusText, new LinearLayout.LayoutParams(-1, dp(28)));

        TextView disclaimer = new TextView(this);
        disclaimer.setText("OSRM dùng tuyến ô tô, chưa tối ưu xe máy tại Việt Nam. Luôn theo biển báo và luật giao thông.");
        disclaimer.setTextSize(10);
        disclaimer.setTextColor(0xFF94A3B8);
        root.addView(disclaimer);

        setContentView(root);
        startButton.setOnClickListener(v -> startRoute());
        gpsTestButton.setOnClickListener(v -> testGps());
        stopButton.setOnClickListener(v -> {
            stopService(new Intent(this, NavigationService.class));
            statusText.setText("Đã dừng điều hướng.");
            Toast.makeText(this, "Đã dừng", Toast.LENGTH_SHORT).show();
        });
    }

    private void requestNeededPermissions() {
        java.util.ArrayList<String> permissions = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!permissions.isEmpty()) {
            requestPermissions(permissions.toArray(new String[0]), REQUEST_PERMISSIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSIONS) {
            boolean locationGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            if (!locationGranted) {
                statusText.setText("Chưa được cấp quyền vị trí. Không thể bắt đầu dẫn đường.");
            }
        }
    }

    private void testGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions();
            statusText.setText("Hãy cấp quyền vị trí rồi kiểm tra GPS lại.");
            return;
        }

        gpsTestButton.setEnabled(false);
        statusText.setText("Đang kiểm tra GPS và vị trí mạng...");
        io.execute(() -> {
            try {
                Location location = getCurrentLocation();
                String source = location.getProvider() == null ? "không rõ nguồn" : location.getProvider();
                String result = String.format(java.util.Locale.US,
                        "Đã định vị: %.6f, %.6f • sai số khoảng ±%.0f m • %s",
                        location.getLatitude(), location.getLongitude(), location.getAccuracy(), source);
                runOnUiThread(() -> {
                    statusText.setText("GPS hoạt động.");
                    summaryText.setText(result);
                    gpsTestButton.setEnabled(true);
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Không xác định được vị trí." : e.getMessage();
                runOnUiThread(() -> {
                    statusText.setText(message);
                    summaryText.setText("Kiểm tra GPS thất bại. Hãy bật Vị trí và thử ở nơi thoáng.");
                    gpsTestButton.setEnabled(true);
                });
            }
        });
    }

    private void startRoute() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions();
            statusText.setText("Hãy cấp quyền vị trí rồi bấm bắt đầu lại.");
            return;
        }
        String destination = destinationInput.getText().toString().trim();
        if (destination.isEmpty()) {
            destinationInput.setError("Nhập điểm đến trước");
            return;
        }

        startButton.setEnabled(false);
        statusText.setText("Đang lấy GPS và tìm đường...");
        summaryText.setText("Đang tạo tuyến đường...");

        io.execute(() -> {
            try {
                Location start = getCurrentLocation();
                if (start == null) {
                    throw new Exception("Chưa lấy được GPS. Hãy bật vị trí và thử lại ở nơi thoáng.");
                }

                JSONObject destinationObject = geocode(destination);
                double destinationLat = destinationObject.getDouble("lat");
                double destinationLon = destinationObject.getDouble("lon");
                JSONObject routeResponse = requestRoute(start.getLatitude(), start.getLongitude(), destinationLat, destinationLon);
                JSONArray routes = routeResponse.getJSONArray("routes");
                if (routes.length() == 0) throw new Exception("Dịch vụ định tuyến không trả về tuyến đường. Thử nhập địa chỉ cụ thể hơn hoặc đổi điểm đến.");
                JSONObject route = routes.getJSONObject(0);
                JSONObject geometry = route.getJSONObject("geometry");
                JSONArray coordinates = geometry.getJSONArray("coordinates");
                if (coordinates.length() < 2) throw new Exception("Tuyến đường trả về không hợp lệ.");

                JSONArray maneuvers = buildManeuvers(route, coordinates);
                JSONObject routeForService = new JSONObject();
                routeForService.put("coordinates", coordinates);
                routeForService.put("maneuvers", maneuvers);

                JSONObject mapData = new JSONObject();
                mapData.put("coordinates", coordinates);
                mapData.put("start", new JSONArray().put(start.getLongitude()).put(start.getLatitude()));
                mapData.put("end", new JSONArray().put(destinationLon).put(destinationLat));

                double distanceKm = route.optDouble("distance", 0) / 1000.0;
                int minutes = (int) Math.ceil(route.optDouble("duration", 0) / 60.0);
                String placeName = destinationObject.optString("display_name", destination);
                String shortName = placeName.split(",")[0];

                Intent serviceIntent = new Intent(this, NavigationService.class);
                serviceIntent.putExtra(NavigationService.EXTRA_ROUTE_JSON, routeForService.toString());
                serviceIntent.putExtra(NavigationService.EXTRA_DESTINATION, shortName);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent);
                else startService(serviceIntent);

                String summary = String.format(java.util.Locale.US,
                        "Đến %s • %.1f km • khoảng %d phút • %d điểm rẽ • GPS ±%.0f m",
                        shortName, distanceKm, minutes, maneuvers.length(), start.getAccuracy());
                String javascript = "drawRoute(" + mapData.toString() + ");";
                runOnUiThread(() -> {
                    summaryText.setText(summary);
                    if (mapLoaded && mapView != null) {
                        mapView.evaluateJavascript(javascript, null);
                    } else {
                        pendingMapJavascript = javascript;
                    }
                    statusText.setText("Đang dẫn đường. Hãy bật thông báo BandNav trong Huawei Health.");
                    startButton.setEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    statusText.setText(e.getMessage() == null ? "Có lỗi khi tạo tuyến đường." : e.getMessage());
                    startButton.setEnabled(true);
                });
            }
        });
    }

    private Location getCurrentLocation() throws Exception {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            throw new Exception("BandNav chưa được cấp quyền vị trí. Vào Cài đặt > Ứng dụng > BandNav > Quyền > Vị trí.");
        }

        LocationManager manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        String[] providers = new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER};
        Location bestCached = null;
        java.util.ArrayList<String> enabledProviders = new java.util.ArrayList<>();

        for (String provider : providers) {
            try {
                if (!manager.isProviderEnabled(provider)) continue;
                enabledProviders.add(provider);
                Location cached = manager.getLastKnownLocation(provider);
                if (cached != null && isUsableLocation(cached)
                        && (bestCached == null || isBetterLocation(cached, bestCached))) {
                    bestCached = cached;
                }
            } catch (SecurityException | IllegalArgumentException ignored) {
                // Try the next provider.
            }
        }

        if (bestCached != null) {
            long ageMs = Math.max(0, System.currentTimeMillis() - bestCached.getTime());
            if (ageMs <= 15_000 && bestCached.getAccuracy() <= 100f) return bestCached;
        }

        if (enabledProviders.isEmpty()) {
            throw new Exception("Không có nguồn định vị đang bật. Hãy bật Dịch vụ vị trí/GPS trong Cài đặt điện thoại.");
        }

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Location> best = new AtomicReference<>(bestCached);
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (location == null || !isUsableLocation(location)) return;
                Location previous = best.get();
                if (previous == null || isBetterLocation(location, previous)) best.set(location);
                // A reasonably accurate fix is enough to begin routing. Keep waiting for GPS
                // when the first result is only a coarse network estimate.
                if (location.getAccuracy() <= 50f) latch.countDown();
            }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        };

        java.util.ArrayList<String> requestedProviders = new java.util.ArrayList<>();
        try {
            for (String provider : enabledProviders) {
                try {
                    manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper());
                    requestedProviders.add(provider);
                } catch (SecurityException | IllegalArgumentException ignored) {
                    // A provider may be advertised but unavailable on this device.
                }
            }
            if (requestedProviders.isEmpty()) {
                throw new Exception("Điện thoại không cho phép lấy vị trí từ GPS hoặc mạng. Kiểm tra quyền vị trí của BandNav.");
            }
            latch.await(20, TimeUnit.SECONDS);
        } catch (SecurityException e) {
            throw new Exception("BandNav chưa được cấp quyền vị trí chính xác.");
        } finally {
            try { manager.removeUpdates(listener); } catch (SecurityException ignored) { }
        }

        Location found = best.get();
        if (found == null) {
            throw new Exception("Không nhận được tín hiệu vị trí sau 20 giây. Bật Vị trí, chọn độ chính xác cao và thử ngoài trời.");
        }
        long ageMs = Math.max(0, System.currentTimeMillis() - found.getTime());
        if (ageMs > 120_000 || found.getAccuracy() > 500f) {
            throw new Exception("Tín hiệu vị trí quá cũ hoặc sai số lớn (" + Math.round(found.getAccuracy())
                    + " m). Hãy thử lại ở nơi thoáng, ngoài trời.");
        }
        return found;
    }

    private boolean isUsableLocation(Location location) {
        if (location == null) return false;
        long ageMs = Math.max(0, System.currentTimeMillis() - location.getTime());
        return ageMs <= 120_000 && location.hasAccuracy() && location.getAccuracy() <= 500f;
    }

    private boolean isBetterLocation(Location candidate, Location current) {
        if (current == null) return true;
        long timeDelta = candidate.getTime() - current.getTime();
        if (timeDelta > 10_000) return true;
        if (timeDelta < -10_000) return false;
        return candidate.getAccuracy() < current.getAccuracy();
    }

    private JSONObject geocode(String query) throws Exception {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
        String url = "https://nominatim.openstreetmap.org/search?q=" + encoded
                + "&format=jsonv2&limit=1&countrycodes=vn&accept-language=vi";
        JSONArray results = new JSONArray(httpGet(url));
        if (results.length() == 0) throw new Exception("Không tìm thấy địa điểm. Thử nhập tên đường/quận rõ hơn.");
        return results.getJSONObject(0);
    }

    private JSONObject requestRoute(double startLat, double startLon, double endLat, double endLon) throws Exception {
        String url = String.format(java.util.Locale.US,
                "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true&alternatives=false",
                startLon, startLat, endLon, endLat);
        JSONObject response = new JSONObject(httpGet(url));
        if (!"Ok".equals(response.optString("code"))) {
            throw new Exception("Không tìm được đường đi phù hợp từ dịch vụ bản đồ.");
        }
        return response;
    }

    private JSONArray buildManeuvers(JSONObject route, JSONArray coordinates) throws Exception {
        JSONArray output = new JSONArray();
        JSONArray legs = route.getJSONArray("legs");
        for (int legIndex = 0; legIndex < legs.length(); legIndex++) {
            JSONArray steps = legs.getJSONObject(legIndex).getJSONArray("steps");
            for (int i = 0; i < steps.length(); i++) {
                JSONObject step = steps.getJSONObject(i);
                JSONObject maneuver = step.getJSONObject("maneuver");
                String type = maneuver.optString("type", "");
                if (type.equals("depart") || type.equals("arrive") || type.equals("continue") || type.equals("new name")) continue;
                JSONArray point = maneuver.optJSONArray("location");
                if (point == null || point.length() < 2) continue;
                int index = nearestCoordinateIndex(coordinates, point.getDouble(0), point.getDouble(1));
                JSONObject item = new JSONObject();
                item.put("index", index);
                item.put("type", type);
                item.put("modifier", maneuver.optString("modifier", ""));
                item.put("name", step.optString("name", ""));
                output.put(item);
            }
        }
        return output;
    }

    private int nearestCoordinateIndex(JSONArray coordinates, double lon, double lat) throws Exception {
        int bestIndex = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < coordinates.length(); i++) {
            JSONArray p = coordinates.getJSONArray(i);
            double d = distanceMeters(lat, lon, p.getDouble(1), p.getDouble(0));
            if (d < bestDistance) {
                bestDistance = d;
                bestIndex = i;
            }
        }
        return bestIndex;
    }

    static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earth = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return earth * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private String httpGet(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(18_000);
        connection.setRequestProperty("User-Agent", "BandNav/1.0 (Android navigation prototype)");
        connection.setRequestProperty("Accept-Language", "vi,en;q=0.8");
        try {
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) throw new Exception("Dịch vụ bản đồ không phản hồi (HTTP " + code + ").");
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) body.append(line);
            reader.close();
            if (code == 429) throw new Exception("Dịch vụ bản đồ đang giới hạn yêu cầu. Chờ một chút rồi thử lại.");
            if (code >= 500) throw new Exception("Máy chủ bản đồ đang tạm thời lỗi (HTTP " + code + "). Thử lại sau.");
            if (code < 200 || code >= 300) throw new Exception("Lỗi dịch vụ bản đồ (HTTP " + code + ").");
            return body.toString();
        } finally {
            connection.disconnect();
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        if (mapView != null) {
            mapView.loadUrl("about:blank");
            mapView.destroy();
            mapView = null;
        }
        io.shutdownNow();
        super.onDestroy();
    }
}
