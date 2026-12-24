package com.company.alop.asset.interfaces.rest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Shared row-mapping, filter normalization, and Haversine geo-distance range filtering for C-end listing catalogs. */
final class ResourceCatalogSupport {

  private static final Set<String> ALLOWED_SORTS = Set.of(
      "DEFAULT", "PRICE_ASC", "PRICE_DESC", "DISTANCE_ASC", "AREA_DESC");

  private static final Map<String, String> CITY_CODE_TO_NAME = Map.ofEntries(
      Map.entry("SHANGHAI", "上海"),
      Map.entry("BEIJING", "北京"),
      Map.entry("SHENZHEN", "深圳"),
      Map.entry("HANGZHOU", "杭州"),
      Map.entry("GUANGZHOU", "广州"),
      Map.entry("CHENGDU", "成都"),
      Map.entry("NANJING", "南京"),
      Map.entry("SUZHOU", "苏州"),
      Map.entry("WUHAN", "武汉"),
      Map.entry("XIAN", "西安"),
      Map.entry("CHONGQING", "重庆"),
      Map.entry("TIANJIN", "天津"));

  private static final Map<String, String> CITY_NAME_TO_CODE = Map.ofEntries(
      Map.entry("上海", "SHANGHAI"),
      Map.entry("北京", "BEIJING"),
      Map.entry("深圳", "SHENZHEN"),
      Map.entry("杭州", "HANGZHOU"),
      Map.entry("广州", "GUANGZHOU"),
      Map.entry("成都", "CHENGDU"),
      Map.entry("南京", "NANJING"),
      Map.entry("苏州", "SUZHOU"),
      Map.entry("武汉", "WUHAN"),
      Map.entry("西安", "XIAN"),
      Map.entry("重庆", "CHONGQING"),
      Map.entry("天津", "TIANJIN"));

  record CityFilter(String cityCode, String cityName) {}

  static CityFilter parseCityFilter(String city, String cityCode) {
    String rawCode = (cityCode != null && !cityCode.isBlank()) ? cityCode.trim().toUpperCase(Locale.ROOT) : null;
    String rawCity = (city != null && !city.isBlank()) ? city.trim() : null;
    if (rawCity != null && rawCity.length() > 1 && rawCity.endsWith("市")) {
      rawCity = rawCity.substring(0, rawCity.length() - 1);
    }
    String normCode = rawCode;
    String normName = null;
    if (rawCity != null) {
      String upper = rawCity.toUpperCase(Locale.ROOT);
      if (CITY_CODE_TO_NAME.containsKey(upper)) {
        normCode = normCode != null ? normCode : upper;
        normName = CITY_CODE_TO_NAME.get(upper);
      } else {
        normName = rawCity;
        if (normCode == null) {
          normCode = CITY_NAME_TO_CODE.getOrDefault(rawCity, upper);
        }
      }
    } else if (normCode != null) {
      normName = CITY_CODE_TO_NAME.get(normCode);
    }
    return new CityFilter(normCode, normName);
  }

  static List<Map<String, Object>> toCityList(List<Map<String, Object>> rows) {
    List<Map<String, Object>> result = new ArrayList<>(rows.size());
    for (Map<String, Object> r : rows) {
      String code = toStr(col(r, "city_code"));
      String name = toStr(col(r, "city_name"));
      if (code != null) code = code.trim().toUpperCase(Locale.ROOT);
      if ((name == null || name.isBlank()) && code != null) {
        name = CITY_CODE_TO_NAME.getOrDefault(code, code);
      }
      if ((code == null || code.isBlank()) && name != null) {
        code = CITY_NAME_TO_CODE.getOrDefault(name, name.toUpperCase(Locale.ROOT));
      }
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("cityCode", code);
      item.put("cityName", name);
      item.put("listingCount", toInt(col(r, "listing_count")));
      result.add(item);
    }
    return result;
  }

  private ResourceCatalogSupport() {}

  static String normalizeTraceId(String traceId) {
    return (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
  }

  static List<String> parseOrientations(String orientationParam) {
    if (orientationParam == null || orientationParam.isBlank()) {
      return List.of();
    }
    return Arrays.stream(orientationParam.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .map(s -> s.toUpperCase(Locale.ROOT))
        .distinct()
        .toList();
  }

  static String normalizeSort(String sortBy) {
    if (sortBy == null || sortBy.isBlank()) return "DEFAULT";
    String norm = sortBy.trim().toUpperCase(Locale.ROOT);
    return ALLOWED_SORTS.contains(norm) ? norm : "DEFAULT";
  }

  static List<Map<String, Object>> mapAndFilterListings(
      List<Map<String, Object>> rows,
      Double userLat,
      Double userLng,
      String locationAddress,
      Integer minDistanceMeters,
      Integer maxDistanceMeters,
      String sortBy,
      int pageNo,
      int pageSize) {
    boolean useGeo = userLat != null && userLng != null;
    List<Map<String, Object>> items = new ArrayList<>(rows.size());
    for (Map<String, Object> r : rows) {
      Map<String, Object> item = toListingMap(r, false);
      if (useGeo) {
        BigDecimal lat = toDecimal(col(r, "latitude"));
        BigDecimal lng = toDecimal(col(r, "longitude"));
        Integer distMeters = (lat != null && lng != null)
            ? haversineMeters(userLat, userLng, lat.doubleValue(), lng.doubleValue())
            : null;
        if (minDistanceMeters != null && (distMeters == null || distMeters < minDistanceMeters)) {
          continue;
        }
        if (maxDistanceMeters != null && (distMeters == null || distMeters > maxDistanceMeters)) {
          continue;
        }
        if (distMeters != null) {
          item.put("distanceMeters", distMeters);
          item.put("distanceFromUserMeters", distMeters);
          item.put("distanceSource", "USER_LOCATION");
          if (locationAddress != null && !locationAddress.isBlank()) {
            item.put("referenceLocation", locationAddress.trim());
          }
        }
      } else {
        item.put("distanceSource", "LANDMARK");
      }
      items.add(item);
    }
    if (useGeo) {
      if ("DISTANCE_ASC".equals(sortBy)) {
        items.sort(Comparator.comparingInt(m -> {
          Object d = m.get("distanceMeters");
          return d instanceof Number n ? n.intValue() : Integer.MAX_VALUE;
        }));
      }
      int from = Math.max(0, (Math.max(1, pageNo) - 1) * pageSize);
      if (from >= items.size()) {
        return List.of();
      }
      int to = Math.min(items.size(), from + pageSize);
      return items.subList(from, to);
    }
    return items;
  }

  static Map<String, Object> toListingMap(Map<String, Object> r, boolean includeFlags) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("resourceUnitId", toLong(col(r, "id")));
    item.put("assetId", toLong(col(r, "asset_id")));
    item.put("spaceId", col(r, "space_id"));
    item.put("resourceCode", toStr(col(r, "resource_code")));
    item.put("resourceName", toStr(col(r, "resource_name")));
    item.put("resourceType", toStr(col(r, "resource_type")));
    item.put("area", toDecimal(col(r, "area")));
    item.put("capacity", col(r, "capacity"));
    if (includeFlags) {
      item.put("rentable", toInt(col(r, "rentable")) == 1);
      item.put("sellable", toInt(col(r, "sellable")) == 1);
    }
    item.put("physicalStatus", toStr(col(r, "physical_status")));
    item.put("saleStatus", toStr(col(r, "sale_status")));

    String cityCode = toStr(col(r, "city_code"));
    String cityName = toStr(col(r, "city_name"));
    BigDecimal monthlyRent = toDecimal(col(r, "monthly_rent"));
    String orientation = toStr(col(r, "orientation"));
    Integer distanceMeters = toIntObj(col(r, "distance_meters"));
    String nearbyLandmark = toStr(col(r, "nearby_landmark"));
    String districtName = toStr(col(r, "district_name"));
    BigDecimal longitude = toDecimal(col(r, "longitude"));
    BigDecimal latitude = toDecimal(col(r, "latitude"));
    String highlightsRaw = toStr(col(r, "highlights"));

    item.put("cityCode", cityCode);
    item.put("cityName", cityName);
    item.put("monthlyRent", monthlyRent);
    item.put("orientation", orientation);
    item.put("distanceMeters", distanceMeters);
    item.put("nearbyLandmark", nearbyLandmark);
    item.put("districtName", districtName);
    item.put("longitude", longitude);
    item.put("latitude", latitude);
    if (highlightsRaw != null && !highlightsRaw.isBlank()) {
      item.put("highlights", Arrays.stream(highlightsRaw.split("[,，]"))
          .map(String::trim)
          .filter(s -> !s.isEmpty())
          .toList());
    } else {
      item.put("highlights", List.of());
    }
    return item;
  }

  static int haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double r = 6_371_000.0;
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
        + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
        * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    return (int) Math.round(r * c);
  }

  static Object col(Map<String, Object> row, String name) {
    if (row.containsKey(name)) return row.get(name);
    String upper = name.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(name.toLowerCase(Locale.ROOT));
  }

  static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  static int toInt(Object val) {
    if (val instanceof Boolean b) return b ? 1 : 0;
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  static Integer toIntObj(Object val) {
    if (val == null) return null;
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  static BigDecimal toDecimal(Object val) {
    if (val == null) return null;
    if (val instanceof BigDecimal bd) return bd;
    return new BigDecimal(String.valueOf(val));
  }
}
