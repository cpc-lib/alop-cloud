package com.company.alop.tax.application.saga;

import com.company.alop.tax.api.dto.TaxRuleDto;
import com.company.alop.tax.api.enums.TaxRuleStatus;
import com.company.alop.tax.application.command.TaxCommandHandler;
import com.company.alop.tax.application.command.TaxCommands;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Coordinates multi-step publication of a new tax rule version and optional superseding
 * of a predecessor rule, recording each executed saga step for auditability.
 */
public class TaxRulePublicationSaga {

  public enum SagaStep {
    SUPERSEDE_PREDECESSOR,
    PUBLISH_NEW_RULE
  }

  public record PublicationOutcome(
      TaxRuleDto publishedRule,
      TaxRuleDto supersededRule,
      List<SagaStep> completedSteps) {
    public PublicationOutcome {
      Objects.requireNonNull(publishedRule, "publishedRule must not be null");
      completedSteps = List.copyOf(completedSteps);
    }
  }

  private final TaxCommandHandler commandHandler;

  public TaxRulePublicationSaga(TaxCommandHandler commandHandler) {
    this.commandHandler = Objects.requireNonNull(commandHandler, "commandHandler must not be null");
  }

  public PublicationOutcome execute(
      TaxCommands.PublishTaxRuleCommand publishCommand,
      TaxCommands.ChangeTaxRuleStatusCommand supersedePredecessorCommand) {
    Objects.requireNonNull(publishCommand, "publishCommand must not be null");
    List<SagaStep> steps = new ArrayList<>();
    TaxRuleDto superseded = null;
    if (supersedePredecessorCommand != null) {
      superseded = commandHandler.transitionStatus(
          supersedePredecessorCommand, TaxRuleStatus.SUPERSEDED);
      steps.add(SagaStep.SUPERSEDE_PREDECESSOR);
    }
    TaxRuleDto published = commandHandler.handle(publishCommand);
    steps.add(SagaStep.PUBLISH_NEW_RULE);
    return new PublicationOutcome(published, superseded, steps);
  }
}
