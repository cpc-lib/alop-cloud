package cc.ivera.alop.operations.domain.dispatch;

import java.util.Comparator;
import java.util.List;

/**
 * Pure domain recommender ranking nearby maintenance technicians by GCJ-02 Haversine distance,
 * workload (activeOrders), and service rating. Zero Spring/MyBatis dependencies.
 */
public final class NearbyTechnicianRecommender {

  private static final double EARTH_RADIUS_METERS = 6_371_000.0;

  private NearbyTechnicianRecommender() {}

  public record TechnicianLocation(
      long technicianId,
      String displayName,
      double latitude,
      double longitude,
      int activeOrders,
      double rating) {}

  public record TechnicianRecommendation(
      long technicianId,
      String displayName,
      int distanceMeters,
      int activeOrders,
      double rating,
      double score) {}

  public static int haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
        + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
            * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    return (int) Math.round(EARTH_RADIUS_METERS * c);
  }

  public static List<TechnicianRecommendation> recommend(
      double orderLat,
      double orderLng,
      List<TechnicianLocation> candidates,
      Integer maxDistanceMeters,
      int limit) {
    if (candidates == null || candidates.isEmpty()) {
      return List.of();
    }
    int safeLimit = limit <= 0 ? 5 : Math.min(50, limit);
    return candidates.stream()
        .map(t -> {
          int dist = haversineMeters(orderLat, orderLng, t.latitude(), t.longitude());
          // Lower score is better: distance (km) + active workload penalty - rating bonus.
          double score = (dist / 1000.0) + (t.activeOrders() * 0.8) - (t.rating() * 0.3);
          return new TechnicianRecommendation(
              t.technicianId(),
              t.displayName(),
              dist,
              t.activeOrders(),
              t.rating(),
              Math.round(score * 100.0) / 100.0);
        })
        .filter(r -> maxDistanceMeters == null || maxDistanceMeters <= 0 || r.distanceMeters() <= maxDistanceMeters)
        .sorted(Comparator.comparingInt(TechnicianRecommendation::distanceMeters)
            .thenComparingInt(TechnicianRecommendation::activeOrders)
            .thenComparing(Comparator.comparingDouble(TechnicianRecommendation::rating).reversed()))
        .limit(safeLimit)
        .toList();
  }
}
