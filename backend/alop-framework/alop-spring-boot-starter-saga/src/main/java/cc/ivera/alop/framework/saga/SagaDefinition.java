package cc.ivera.alop.framework.saga;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Ordered, immutable saga definition: a saga type plus its forward steps and optional compensations.
 */
public final class SagaDefinition {

  public record Step(String name, int seq, SagaStepHandler action, SagaCompensationHandler compensation) {

    public Step {
      Objects.requireNonNull(name, "step name must not be null");
      if (name.isBlank()) {
        throw new IllegalArgumentException("step name must not be blank");
      }
      if (seq <= 0) {
        throw new IllegalArgumentException("step seq must be positive");
      }
      Objects.requireNonNull(action, "step action must not be null");
    }

    public boolean hasCompensation() {
      return compensation != null;
    }
  }

  private final String type;
  private final List<Step> steps;

  private SagaDefinition(String type, List<Step> steps) {
    this.type = type;
    this.steps = steps;
  }

  public static SagaDefinition of(String type, Step... steps) {
    Objects.requireNonNull(type, "type must not be null");
    if (type.isBlank()) {
      throw new IllegalArgumentException("saga type must not be blank");
    }
    Objects.requireNonNull(steps, "steps must not be null");
    if (steps.length == 0) {
      throw new IllegalArgumentException("saga " + type + " must declare at least one step");
    }
    List<Step> ordered = new ArrayList<>(List.of(steps));
    ordered.sort((left, right) -> Integer.compare(left.seq(), right.seq()));
    Set<String> names = new HashSet<>();
    Set<Integer> seqs = new HashSet<>();
    for (Step step : ordered) {
      if (!names.add(step.name())) {
        throw new IllegalArgumentException("duplicate saga step name: " + step.name());
      }
      if (!seqs.add(step.seq())) {
        throw new IllegalArgumentException("duplicate saga step seq: " + step.seq());
      }
    }
    return new SagaDefinition(type, List.copyOf(ordered));
  }

  public String type() {
    return type;
  }

  public List<Step> steps() {
    return steps;
  }
}
