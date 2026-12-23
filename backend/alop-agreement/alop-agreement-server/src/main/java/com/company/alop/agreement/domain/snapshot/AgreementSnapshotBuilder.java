package com.company.alop.agreement.domain.snapshot;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the signing snapshot payload required by agreement DOMAIN-SPEC V6.3: chargeable area,
 * property fee rate/period, utility meter/tariff policy references, parking profile and
 * move-in/move-out meter reading references.
 */
public final class AgreementSnapshotBuilder {

  private BigDecimal chargeableAreaSnapshot;
  private String propertyFeeRate;
  private String propertyFeePeriod;
  private final List<String> utilityMeterBindings = new ArrayList<>();
  private final List<String> utilityTariffPolicyIds = new ArrayList<>();
  private String parkingProfileSnapshot;
  private final List<String> meterReadingReferences = new ArrayList<>();

  public AgreementSnapshotBuilder chargeableArea(BigDecimal area) {
    this.chargeableAreaSnapshot = area;
    return this;
  }

  public AgreementSnapshotBuilder propertyFee(String rate, String period) {
    this.propertyFeeRate = rate;
    this.propertyFeePeriod = period;
    return this;
  }

  public AgreementSnapshotBuilder addUtilityMeterBinding(String binding) {
    if (binding != null && !binding.isBlank()) utilityMeterBindings.add(binding.trim());
    return this;
  }

  public AgreementSnapshotBuilder addUtilityTariffPolicy(String policyId) {
    if (policyId != null && !policyId.isBlank()) utilityTariffPolicyIds.add(policyId.trim());
    return this;
  }

  public AgreementSnapshotBuilder parkingProfile(String profileJson) {
    this.parkingProfileSnapshot = profileJson;
    return this;
  }

  public AgreementSnapshotBuilder addMeterReadingReference(String reference) {
    if (reference != null && !reference.isBlank()) meterReadingReferences.add(reference.trim());
    return this;
  }

  public String buildJson() {
    StringBuilder sb = new StringBuilder("{");
    sb.append("\"chargeableAreaSnapshot\":")
        .append(chargeableAreaSnapshot == null ? "null" : chargeableAreaSnapshot.toPlainString());
    sb.append(",\"propertyFeeRate\":").append(quote(propertyFeeRate));
    sb.append(",\"propertyFeePeriod\":").append(quote(propertyFeePeriod));
    sb.append(",\"utilityMeterBindings\":").append(stringArray(utilityMeterBindings));
    sb.append(",\"utilityTariffPolicyIds\":").append(stringArray(utilityTariffPolicyIds));
    sb.append(",\"parkingProfileSnapshot\":").append(quote(parkingProfileSnapshot));
    sb.append(",\"meterReadingReferences\":").append(stringArray(meterReadingReferences));
    sb.append('}');
    return sb.toString();
  }

  private static String stringArray(List<String> values) {
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < values.size(); i++) {
      if (i > 0) sb.append(',');
      sb.append(quote(values.get(i)));
    }
    return sb.append(']').toString();
  }

  private static String quote(String value) {
    if (value == null) return "null";
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }
}
