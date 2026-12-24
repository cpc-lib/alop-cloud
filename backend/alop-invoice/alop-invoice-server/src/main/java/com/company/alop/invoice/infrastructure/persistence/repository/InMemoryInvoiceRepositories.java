package com.company.alop.invoice.infrastructure.persistence.repository;

import com.company.alop.invoice.api.enums.InvoiceStatus;
import com.company.alop.invoice.domain.application.InvoiceApplicationRecord;
import com.company.alop.invoice.domain.delivery.DeliveryInstruction;
import com.company.alop.invoice.domain.invoice.Invoice;
import com.company.alop.invoice.domain.redflush.RedFlushApplication;
import com.company.alop.invoice.domain.redflush.RedFlushStatus;
import com.company.alop.invoice.domain.relation.InvoiceRelation;
import com.company.alop.invoice.domain.repository.DeliveryInstructionRepository;
import com.company.alop.invoice.domain.repository.InvoiceApplicationRepository;
import com.company.alop.invoice.domain.repository.InvoiceRelationRepository;
import com.company.alop.invoice.domain.repository.InvoiceRepository;
import com.company.alop.invoice.domain.repository.RedFlushApplicationRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe, strictly tenant-isolated in-memory repository implementations for unit/saga testing. */
public final class InMemoryInvoiceRepositories {

  private InMemoryInvoiceRepositories() {}

  private record TenantKey(long tenantId, long id) {}

  public static final class Invoices implements InvoiceRepository {
    private final Map<TenantKey, Invoice> store = new ConcurrentHashMap<>();

    @Override
    public Optional<Invoice> findById(long tenantId, long invoiceId) {
      return Optional.ofNullable(store.get(new TenantKey(tenantId, invoiceId)));
    }

    @Override
    public void save(Invoice invoice) {
      store.put(new TenantKey(invoice.tenantId(), invoice.id()), invoice);
    }
  }

  public static final class Applications implements InvoiceApplicationRepository {
    private final Map<TenantKey, InvoiceApplicationRecord> store = new ConcurrentHashMap<>();

    @Override
    public Optional<InvoiceApplicationRecord> findById(long tenantId, long applicationId) {
      return Optional.ofNullable(store.get(new TenantKey(tenantId, applicationId)));
    }

    @Override
    public Optional<InvoiceApplicationRecord> findByApplicationNo(long tenantId, String applicationNo) {
      return store.values().stream()
          .filter(a -> a.tenantId() == tenantId && a.applicationNo().equals(applicationNo))
          .findFirst();
    }

    @Override
    public List<InvoiceApplicationRecord> listUnknown(int limit) {
      return store.values().stream()
          .filter(a -> a.status() == InvoiceStatus.UNKNOWN)
          .limit(Math.max(1, limit))
          .toList();
    }

    @Override
    public void save(InvoiceApplicationRecord application) {
      store.put(new TenantKey(application.tenantId(), application.id()), application);
    }
  }

  public static final class RedFlushes implements RedFlushApplicationRepository {
    private final Map<TenantKey, RedFlushApplication> store = new ConcurrentHashMap<>();

    @Override
    public Optional<RedFlushApplication> findById(long tenantId, long redFlushApplicationId) {
      return Optional.ofNullable(store.get(new TenantKey(tenantId, redFlushApplicationId)));
    }

    @Override
    public List<RedFlushApplication> listUnknown(int limit) {
      return store.values().stream()
          .filter(a -> a.status() == RedFlushStatus.UNKNOWN)
          .limit(Math.max(1, limit))
          .toList();
    }

    @Override
    public void save(RedFlushApplication redFlushApplication) {
      store.put(new TenantKey(redFlushApplication.tenantId(), redFlushApplication.id()), redFlushApplication);
    }
  }

  public static final class Relations implements InvoiceRelationRepository {
    private final Map<TenantKey, InvoiceRelation> store = new ConcurrentHashMap<>();

    @Override
    public List<InvoiceRelation> findBySourceInvoiceId(long tenantId, long sourceInvoiceId) {
      return store.values().stream()
          .filter(r -> r.tenantId() == tenantId && r.sourceInvoiceId() == sourceInvoiceId)
          .toList();
    }

    @Override
    public void save(InvoiceRelation relation) {
      store.put(new TenantKey(relation.tenantId(), relation.id()), relation);
    }
  }

  public static final class Deliveries implements DeliveryInstructionRepository {
    private final Map<TenantKey, DeliveryInstruction> store = new ConcurrentHashMap<>();

    @Override
    public Optional<DeliveryInstruction> findById(long tenantId, long instructionId) {
      return Optional.ofNullable(store.get(new TenantKey(tenantId, instructionId)));
    }

    @Override
    public List<DeliveryInstruction> findByInvoiceId(long tenantId, long invoiceId) {
      return store.values().stream()
          .filter(d -> d.tenantId() == tenantId && d.invoiceId() == invoiceId)
          .toList();
    }

    @Override
    public void save(DeliveryInstruction instruction) {
      store.put(new TenantKey(instruction.tenantId(), instruction.id()), instruction);
    }
  }
}
