package com.example.bandnav;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class NavigationService extends Service implements LocationListener {
    public static final String EXTRA_ROUTE_JSON = "route_json";
    public static final String EXTRA_DESTINATION = "destination";

    private static final String CHANNEL_ONGOING = "bandnav_ongoing";
    private static final String CHANNEL_GUIDANCE = "bandnav_guidance";
    private static final int ONGOING_NOTIFICATION_ID = 7101;
    private static final int GUIDANCE_NOTIFICATION_ID = 7102;

    private final List<Point> geometry = new ArrayList<>();
    private final List<Maneuver> maneuvers = new ArrayList<>();
    private double[] cumulativeMeters;
    private LocationManager locationManager;
    private String destinationName = "điểm đến";
    private int lastManeuverIndex = -1;
    private int lastDistanceBucket = Integer.MIN_VALUE;
    private int lastOffRouteBucket = Integer.MIN_VALUE;
    private int lastArrivalBucket = Integer.MIN_VALUE;
    private int lastAlertedManeuverIndex = -1;
    private boolean alertedWithin300m = false;
    private boolean alertedWithin100m = false;
    private boolean routeReady = false;

    @Override
    public void onCreate() {
        super.onCreate();
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        createNotificationChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundNow();
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        String routeJson = intent.getStringExtra(EXTRA_ROUTE_JSON);
        destinationName = intent.getStringExtra(EXTRA_DESTINATION);
        if (destinationName == null || destinationName.trim().isEmpty()) destinationName = "điểm đến";

        try {
            readRoute(routeJson);
            routeReady = geometry.size() > 1;
        } catch (Exception e) {
            postGuidance("Không đọc được tuyến đường", "Hãy mở BandNav và tạo tuyến mới.");
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!routeReady) {
            postGuidance("Tuyến đường không hợp lệ", "Hãy thử tìm đường lại.");
            stopSelf();
            return START_NOT_STICKY;
        }

        requestLocationUpdates();
        return START_STICKY;
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            NotificationChannel ongoing = new NotificationChannel(
                    CHANNEL_ONGOING, "BandNav – Điều hướng thường trực", NotificationManager.IMPORTANCE_LOW);
            ongoing.setDescription("Luôn hiển thị hướng rẽ hiện tại khi BandNav đang dẫn đường.");
            ongoing.setShowBadge(false);
            ongoing.setSound(null, null);
            ongoing.enableVibration(false);
            NotificationChannel guidance = new NotificationChannel(
                    CHANNEL_GUIDANCE, "Chỉ dẫn rẽ đường", NotificationManager.IMPORTANCE_DEFAULT);
            guidance.setDescription("Khoảng cách còn lại đến điểm rẽ tiếp theo.");
            guidance.setShowBadge(true);
            manager.createNotificationChannel(ongoing);
            manager.createNotificationChannel(guidance);
        }
    }

    private void startForegroundNow() {
        Notification notification = buildNotification(CHANNEL_ONGOING,
                "BandNav – Đang chuẩn bị", "Đang kiểm tra vị trí điện thoại...", true, true);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ONGOING_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(ONGOING_NOTIFICATION_ID, notification);
        }
    }

    private Notification buildNotification(String channel, String title, String body,
                                           boolean ongoing, boolean onlyAlertOnce) {
        Intent openApp = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, openApp,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        : PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channel)
                : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.ic_menu_directions)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(pendingIntent)
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(onlyAlertOnce)
                .setAutoCancel(false);
        return builder.build();
    }

    private void postGuidance(String title, String body) {
        postGuidance(title, body, true);
    }

    private void postGuidance(String title, String body, boolean sendWatchAlert) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);

        // Update the same foreground notification ID: this keeps one persistent BandNav
        // notification on the phone instead of leaving a stale "preparing" message.
        manager.notify(ONGOING_NOTIFICATION_ID,
                buildNotification(CHANNEL_ONGOING, title, body, true, true));

        // Send a normal notification for important route events. Huawei Health mirrors
        // ordinary phone notifications; the ongoing card alone may be treated as silent.
        if (sendWatchAlert) {
            manager.notify(GUIDANCE_NOTIFICATION_ID,
                    buildNotification(CHANNEL_GUIDANCE, title, body, false, false));
        }
    }

    private void readRoute(String json) throws Exception {
        geometry.clear();
        maneuvers.clear();
        JSONObject root = new JSONObject(json);
        JSONArray coordinates = root.getJSONArray("coordinates");
        for (int i = 0; i < coordinates.length(); i++) {
            JSONArray pair = coordinates.getJSONArray(i);
            geometry.add(new Point(pair.getDouble(1), pair.getDouble(0)));
        }
        JSONArray items = root.optJSONArray("maneuvers");
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                maneuvers.add(new Maneuver(
                        item.optInt("index", 0),
                        item.optString("type", "turn"),
                        item.optString("modifier", ""),
                        item.optString("name", "")));
            }
        }

        cumulativeMeters = new double[geometry.size()];
        cumulativeMeters[0] = 0;
        for (int i = 1; i < geometry.size(); i++) {
            Point a = geometry.get(i - 1);
            Point b = geometry.get(i);
            cumulativeMeters[i] = cumulativeMeters[i - 1] + distanceMeters(a.lat, a.lon, b.lat, b.lon);
        }
        lastManeuverIndex = -1;
        lastDistanceBucket = Integer.MIN_VALUE;
        lastOffRouteBucket = Integer.MIN_VALUE;
        lastArrivalBucket = Integer.MIN_VALUE;
        lastAlertedManeuverIndex = -1;
        alertedWithin300m = false;
        alertedWithin100m = false;
    }

    private void requestLocationUpdates() {
        try {
            boolean hasFine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            boolean hasCoarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            if (!hasFine && !hasCoarse) {
                postGuidance("Thiếu quyền vị trí", "Mở Cài đặt > Ứng dụng > BandNav > Quyền > Vị trí.", true);
                return;
            }

            List<String> providers = new ArrayList<>();
            if (hasFine && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                providers.add(LocationManager.GPS_PROVIDER);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                providers.add(LocationManager.NETWORK_PROVIDER);
            }

            if (providers.isEmpty()) {
                postGuidance("Chưa bật định vị", "Bật Vị trí/GPS trên điện thoại rồi tạo tuyến lại.", true);
                return;
            }

            boolean registered = false;
            for (String provider : providers) {
                try {
                    locationManager.requestLocationUpdates(provider, 2000L, 3f, this, Looper.getMainLooper());
                    registered = true;
                } catch (SecurityException | IllegalArgumentException ignored) {
                    // Continue with another enabled provider if this one is unavailable.
                }
            }
            if (!registered) {
                postGuidance("Không khởi động được GPS", "Kiểm tra quyền vị trí chính xác của BandNav.", true);
            } else {
                postGuidance("Đang đến " + destinationName, "Đang chờ vị trí GPS để cập nhật lượt rẽ.", true);
            }
        } catch (SecurityException e) {
            postGuidance("Không lấy được GPS", "Kiểm tra quyền Vị trí của BandNav trong Cài đặt.", true);
        }
    }

    @Override
    public void onLocationChanged(Location location) {
        if (!routeReady || location == null || geometry.isEmpty()) return;
        int nearestIndex = 0;
        double nearestDistance = Double.MAX_VALUE;
        for (int i = 0; i < geometry.size(); i++) {
            Point p = geometry.get(i);
            double d = distanceMeters(location.getLatitude(), location.getLongitude(), p.lat, p.lon);
            if (d < nearestDistance) {
                nearestDistance = d;
                nearestIndex = i;
            }
        }

        if (nearestDistance > 100) {
            int offRouteBucket = (int) (nearestDistance / 100.0);
            if (offRouteBucket != lastOffRouteBucket) {
                postGuidance("Có thể đã lệch tuyến", "Cách tuyến khoảng " + Math.round(nearestDistance)
                        + " m. Mở BandNav để kiểm tra.", true);
                lastOffRouteBucket = offRouteBucket;
            }
            return;
        }
        lastOffRouteBucket = Integer.MIN_VALUE;

        Maneuver next = null;
        for (Maneuver maneuver : maneuvers) {
            if (maneuver.index > nearestIndex + 2) {
                next = maneuver;
                break;
            }
        }

        double destinationRemaining = Math.max(0, cumulativeMeters[cumulativeMeters.length - 1] - cumulativeMeters[nearestIndex]);
        if (next == null) {
            int arrivalBucket = distanceBucket(destinationRemaining);
            if (arrivalBucket != lastArrivalBucket) {
                boolean sendAlert = lastArrivalBucket == Integer.MIN_VALUE || destinationRemaining <= 100;
                if (destinationRemaining <= 100) {
                    postGuidance("Đã đến gần điểm đến", "Bạn đã đến " + destinationName + ".", true);
                } else {
                    postGuidance("Tiếp tục đi thẳng", "Không còn điểm rẽ phía trước; còn "
                            + formatDistance(destinationRemaining) + " đến " + destinationName + ".", sendAlert);
                }
                lastArrivalBucket = arrivalBucket;
            }
            return;
        }
        lastArrivalBucket = Integer.MIN_VALUE;

        double turnRemaining = Math.max(0, cumulativeMeters[Math.min(next.index, cumulativeMeters.length - 1)] - cumulativeMeters[nearestIndex]);
        int bucket = distanceBucket(turnRemaining);
        boolean newManeuver = next.index != lastAlertedManeuverIndex;
        if (newManeuver) {
            lastAlertedManeuverIndex = next.index;
            alertedWithin300m = false;
            alertedWithin100m = false;
        }

        boolean sendWatchAlert = newManeuver;
        if (!alertedWithin300m && turnRemaining <= 300) {
            alertedWithin300m = true;
            sendWatchAlert = true;
        }
        if (!alertedWithin100m && turnRemaining <= 100) {
            alertedWithin100m = true;
            sendWatchAlert = true;
        }

        if (next.index != lastManeuverIndex || bucket != lastDistanceBucket) {
            String instruction = instructionFor(next);
            String title = instruction + " sau " + formatDistance(turnRemaining);
            String road = next.name.trim().isEmpty() ? "" : " • " + next.name.trim();
            String body = "Còn " + formatDistance(turnRemaining) + " đến điểm rẽ" + road
                    + ". Đích còn " + formatDistance(destinationRemaining) + ".";
            postGuidance(title, body, sendWatchAlert);
            lastManeuverIndex = next.index;
            lastDistanceBucket = bucket;
        }
    }

    private int distanceBucket(double meters) {
        if (meters > 1500) return (int) (meters / 500.0);
        if (meters > 300) return (int) (meters / 100.0);
        return (int) (meters / 50.0);
    }

    private String instructionFor(Maneuver m) {
        String direction;
        switch (m.modifier) {
            case "left": direction = "rẽ trái"; break;
            case "slight left": direction = "chếch trái"; break;
            case "sharp left": direction = "rẽ gắt trái"; break;
            case "right": direction = "rẽ phải"; break;
            case "slight right": direction = "chếch phải"; break;
            case "sharp right": direction = "rẽ gắt phải"; break;
            case "uturn": direction = "quay đầu"; break;
            case "straight": direction = "đi thẳng"; break;
            default: direction = "tiếp tục"; break;
        }
        switch (m.type) {
            case "roundabout":
            case "rotary": return "vào vòng xuyến";
            case "exit roundabout":
            case "exit rotary": return "ra khỏi vòng xuyến";
            case "fork": return "chọn nhánh " + direction;
            case "merge": return "nhập làn";
            case "on ramp": return "vào đường dẫn";
            case "off ramp": return "ra đường dẫn";
            case "end of road": return "cuối đường, " + direction;
            default: return direction;
        }
    }

    private String formatDistance(double meters) {
        if (meters >= 1000) return String.format(Locale.US, "%.1f km", meters / 1000.0);
        int rounded = (int) (Math.round(meters / 10.0) * 10);
        return rounded + " m";
    }

    private double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earth = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return earth * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    @Override public void onProviderEnabled(String provider) { }
    @Override public void onProviderDisabled(String provider) { }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

    @Override
    public void onDestroy() {
        if (locationManager != null) {
            try { locationManager.removeUpdates(this); } catch (SecurityException ignored) { }
        }
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(GUIDANCE_NOTIFICATION_ID);
            manager.cancel(ONGOING_NOTIFICATION_ID);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private static class Point {
        final double lat;
        final double lon;
        Point(double lat, double lon) { this.lat = lat; this.lon = lon; }
    }

    private static class Maneuver {
        final int index;
        final String type;
        final String modifier;
        final String name;
        Maneuver(int index, String type, String modifier, String name) {
            this.index = index;
            this.type = type;
            this.modifier = modifier;
            this.name = name;
        }
    }
}
