package cc.ivera.alop.operations.domain.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.operations.domain.dispatch.NearbyTechnicianRecommender.TechnicianLocation;
import cc.ivera.alop.operations.domain.dispatch.NearbyTechnicianRecommender.TechnicianRecommendation;
import java.util.List;
import org.junit.jupiter.api.Test;

class NearbyTechnicianRecommenderTest {

  @Test
  void recommend_ranksByDistanceThenWorkloadAndFiltersByRadius() {
    List<TechnicianLocation> pool = List.of(
        new TechnicianLocation(1L, "远师傅", 31.2800, 121.5200, 0, 5.0),
        new TechnicianLocation(2L, "近师傅-忙", 31.2245, 121.4455, 3, 4.8),
        new TechnicianLocation(3L, "近师傅-闲", 31.2245, 121.4455, 0, 4.9),
        new TechnicianLocation(4L, "中师傅", 31.2350, 121.4600, 1, 4.7));

    List<TechnicianRecommendation> recs = NearbyTechnicianRecommender.recommend(
        31.2240, 121.4450, pool, 5000, 10);

    assertEquals(3, recs.size()); // 远师傅 (>5km) filtered out
    assertEquals(3L, recs.get(0).technicianId());
    assertEquals(2L, recs.get(1).technicianId());
    assertEquals(4L, recs.get(2).technicianId());
    assertTrue(recs.get(0).distanceMeters() < 200);
  }
}
