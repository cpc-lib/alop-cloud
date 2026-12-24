package com.company.alop.workflow.domain.specification;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.workflow.api.enums.WorkflowProcessKey;
import com.company.alop.workflow.domain.model.WorkflowErrors;
import com.company.alop.workflow.domain.processdefinition.WorkflowProcessDefinition;

/** Domain specification validating workflow process keys, versions, and business type bindings. */
public final class ProcessDefinitionSpecification {

    public boolean isSatisfiedBy(WorkflowProcessDefinition definition, String businessType) {
        return definition != null
                && definition.active()
                && WorkflowProcessKey.fromCode(definition.processKey()).isPresent()
                && definition.supportsBusinessType(businessType);
    }

    public void validateKey(String processKey) {
        if (WorkflowProcessKey.fromCode(processKey).isEmpty()) {
            throw new BusinessException(WorkflowErrors.INVALID_PROCESS_KEY);
        }
    }
}
