package cc.ivera.alop.framework.job;

/**
 * Functional handler for tenant-scoped managed jobs.
 */
@FunctionalInterface
public interface ManagedJobHandler {

    JobResult execute(JobExecutionContext context);
}
