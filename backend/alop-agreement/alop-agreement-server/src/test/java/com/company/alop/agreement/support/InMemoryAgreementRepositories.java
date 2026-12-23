package com.company.alop.agreement.support;

import com.company.alop.agreement.application.handler.AgreementEventPublisher;
import com.company.alop.agreement.application.handler.AgreementTransactionPort;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.change.AgreementChange;
import com.company.alop.agreement.domain.event.DomainEvent;
import com.company.alop.agreement.domain.handover.HandoverItem;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.item.AgreementItem;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.repository.AgreementChangeRepository;
import com.company.alop.agreement.domain.repository.AgreementItemRepository;
import com.company.alop.agreement.domain.repository.AgreementPartyRepository;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.domain.repository.AgreementSignSagaRepository;
import com.company.alop.agreement.domain.repository.AgreementSnapshotRepository;
import com.company.alop.agreement.domain.repository.HandoverRepository;
import com.company.alop.agreement.domain.repository.RenewalPriorityRepository;
import com.company.alop.agreement.domain.repository.ResourceTransferRepository;
import com.company.alop.agreement.domain.repository.ResourceTransferSagaRepository;
import com.company.alop.agreement.domain.repository.SignatureProcessRepository;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.agreement.domain.saga.AgreementSignSaga;
import com.company.alop.agreement.domain.saga.ResourceTransferSaga;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.domain.snapshot.AgreementSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** In-memory repository bundle mirroring optimistic CAS semantics for application TDD tests. */
public final class InMemoryAgreementRepositories {

  public final AgreementRepo agreements = new AgreementRepo();
  public final ItemRepo items = new ItemRepo();
  public final PartyRepo parties = new PartyRepo();
  public final ChangeRepo changes = new ChangeRepo();
  public final SnapshotRepo snapshots = new SnapshotRepo();
  public final SignatureRepo signatures = new SignatureRepo();
  public final HandoverRepo handovers = new HandoverRepo();
  public final RenewalRepo renewals = new RenewalRepo();
  public final TransferRepo transfers = new TransferRepo();
  public final SignSagaRepo signSagas = new SignSagaRepo();
  public final TransferSagaRepo transferSagas = new TransferSagaRepo();
  public final RecordingPublisher publisher = new RecordingPublisher();

  public AgreementTransactionPort txPort() {
    return AgreementTransactionPort.direct();
  }

  public static final class RecordingPublisher implements AgreementEventPublisher {
    public final List<DomainEvent> events = new ArrayList<>();

    @Override
    public void publish(List<DomainEvent> events) {
      this.events.addAll(events);
    }
  }

  public static final class AgreementRepo implements AgreementRepository {
    final Map<Long, Agreement> rows = new LinkedHashMap<>();
    final Map<Long, Integer> versions = new LinkedHashMap<>();

    @Override public void create(Agreement a) {
      rows.put(a.id(), a);
      versions.put(a.id(), a.version());
    }
    @Override public Optional<Agreement> findById(long tenantId, long id) {
      Agreement a = rows.get(id);
      return a != null && a.tenantId() == tenantId ? Optional.of(a) : Optional.empty();
    }
    @Override public Optional<Agreement> findByAgreementNo(long tenantId, String no) {
      return rows.values().stream()
          .filter(a -> a.tenantId() == tenantId && a.agreementNo().equals(no)).findFirst();
    }
    @Override public List<Agreement> listByTenant(long tenantId) {
      return rows.values().stream().filter(a -> a.tenantId() == tenantId).toList();
    }
    @Override public List<Agreement> listByCustomer(long tenantId, long customerId) {
      return rows.values().stream()
          .filter(a -> a.tenantId() == tenantId && a.customerId() == customerId).toList();
    }
    @Override public boolean save(Agreement a, int expectedVersion) {
      if (!rows.containsKey(a.id())) return false;
      Integer current = versions.get(a.id());
      if (current == null || current != expectedVersion) return false;
      versions.put(a.id(), a.version());
      return true;
    }
  }

  public static final class ItemRepo implements AgreementItemRepository {
    final Map<Long, AgreementItem> rows = new LinkedHashMap<>();
    @Override public void create(AgreementItem i) { rows.put(i.id(), i); }
    @Override public void save(AgreementItem i) { rows.put(i.id(), i); }
    @Override public List<AgreementItem> listByAgreement(long tenantId, long agreementId) {
      return rows.values().stream()
          .filter(i -> i.tenantId() == tenantId && i.agreementId() == agreementId).toList();
    }
    @Override public Optional<AgreementItem> findById(long tenantId, long id) {
      AgreementItem i = rows.get(id);
      return i != null && i.tenantId() == tenantId ? Optional.of(i) : Optional.empty();
    }
  }

  public static final class PartyRepo implements AgreementPartyRepository {
    public final Map<Long, AgreementParty> rows = new LinkedHashMap<>();
    final Map<Long, Integer> versions = new LinkedHashMap<>();
    @Override public void create(AgreementParty p) { rows.put(p.id(), p); versions.put(p.id(), p.version()); }
    @Override public Optional<AgreementParty> findById(long tenantId, long id) {
      AgreementParty p = rows.get(id);
      return p != null && p.tenantId() == tenantId ? Optional.of(p) : Optional.empty();
    }
    @Override public List<AgreementParty> listByAgreement(long tenantId, long agreementId, boolean includeRemoved) {
      return rows.values().stream()
          .filter(p -> p.tenantId() == tenantId && p.agreementId() == agreementId)
          .filter(p -> includeRemoved || "ACTIVE".equals(p.status()))
          .toList();
    }
    @Override public boolean update(AgreementParty p, int expectedVersion) {
      Integer current = versions.get(p.id());
      if (current == null || current != expectedVersion) return false;
      versions.put(p.id(), p.version());
      return true;
    }
  }

  public static final class ChangeRepo implements AgreementChangeRepository {
    final Map<Long, AgreementChange> rows = new LinkedHashMap<>();
    @Override public void create(AgreementChange c) { rows.put(c.id(), c); }
    @Override public void save(AgreementChange c) { rows.put(c.id(), c); }
    @Override public Optional<AgreementChange> findById(long tenantId, long id) {
      AgreementChange c = rows.get(id);
      return c != null && c.tenantId() == tenantId ? Optional.of(c) : Optional.empty();
    }
    @Override public List<AgreementChange> listByAgreement(long tenantId, long agreementId) {
      return rows.values().stream()
          .filter(c -> c.tenantId() == tenantId && c.agreementId() == agreementId).toList();
    }
  }

  public static final class SnapshotRepo implements AgreementSnapshotRepository {
    final List<AgreementSnapshot> rows = new ArrayList<>();
    @Override public void create(AgreementSnapshot s) { rows.add(s); }
    @Override public List<AgreementSnapshot> listByAgreement(long tenantId, long agreementId) {
      return rows.stream().filter(s -> s.tenantId() == tenantId && s.agreementId() == agreementId).toList();
    }
    @Override public Optional<AgreementSnapshot> findLatest(long tenantId, long agreementId, String type) {
      return listByAgreement(tenantId, agreementId).stream()
          .filter(s -> s.snapshotType().equals(type))
          .max((a, b) -> Integer.compare(a.snapshotVersion(), b.snapshotVersion()));
    }
  }

  public static final class SignatureRepo implements SignatureProcessRepository {
    final Map<Long, SignatureProcess> rows = new LinkedHashMap<>();
    @Override public void create(SignatureProcess p) { rows.put(p.id(), p); }
    @Override public void save(SignatureProcess p) { rows.put(p.id(), p); }
    @Override public Optional<SignatureProcess> findByAgreementId(long tenantId, long agreementId) {
      return rows.values().stream()
          .filter(p -> p.tenantId() == tenantId && p.agreementId() == agreementId).findFirst();
    }
  }

  public static final class HandoverRepo implements HandoverRepository {
    final Map<Long, HandoverOrder> rows = new LinkedHashMap<>();
    final List<HandoverItem> items = new ArrayList<>();
    @Override public void create(HandoverOrder o) { rows.put(o.id(), o); }
    @Override public void addItem(HandoverItem i) { items.add(i); }
    @Override public void save(HandoverOrder o) { rows.put(o.id(), o); }
    @Override public Optional<HandoverOrder> findById(long tenantId, long id) {
      HandoverOrder o = rows.get(id);
      if (o == null || o.tenantId() != tenantId) return Optional.empty();
      HandoverOrder copy = HandoverOrder.rehydrate(
          o.id(), o.tenantId(), o.handoverNo(), o.agreementId(), o.handoverType(), o.plannedAt(),
          o.completedAt(), o.status(), o.signedFileId(),
          items.stream().filter(i -> i.handoverOrderId() == id && i.tenantId() == tenantId).toList());
      return Optional.of(copy);
    }
    @Override public List<HandoverOrder> listByAgreement(long tenantId, long agreementId) {
      return rows.values().stream()
          .filter(o -> o.tenantId() == tenantId && o.agreementId() == agreementId)
          .map(o -> findById(tenantId, o.id()).orElseThrow()).toList();
    }
  }

  public static final class RenewalRepo implements RenewalPriorityRepository {
    final Map<Long, RenewalPriority> rows = new LinkedHashMap<>();
    @Override public void create(RenewalPriority p) { rows.put(p.id(), p); }
    @Override public void save(RenewalPriority p) { rows.put(p.id(), p); }
    @Override public Optional<RenewalPriority> findById(long tenantId, long id) {
      RenewalPriority p = rows.get(id);
      return p != null && p.tenantId() == tenantId ? Optional.of(p) : Optional.empty();
    }
    @Override public List<RenewalPriority> listByAgreement(long tenantId, long agreementId) {
      return rows.values().stream()
          .filter(p -> p.tenantId() == tenantId && p.agreementId() == agreementId).toList();
    }
  }

  public static final class TransferRepo implements ResourceTransferRepository {
    final Map<Long, ResourceTransfer> rows = new LinkedHashMap<>();
    final Map<Long, Integer> versions = new LinkedHashMap<>();
    @Override public void create(ResourceTransfer t) { rows.put(t.id(), t); versions.put(t.id(), t.version()); }
    @Override public Optional<ResourceTransfer> findById(long tenantId, long id) {
      ResourceTransfer t = rows.get(id);
      return t != null && t.tenantId() == tenantId ? Optional.of(t) : Optional.empty();
    }
    @Override public List<ResourceTransfer> listByAgreement(long tenantId, long agreementId) {
      return rows.values().stream()
          .filter(t -> t.tenantId() == tenantId && t.agreementId() == agreementId).toList();
    }
    @Override public boolean save(ResourceTransfer t, int expectedVersion) {
      Integer current = versions.get(t.id());
      if (current == null || current != expectedVersion) return false;
      versions.put(t.id(), t.version());
      return true;
    }
  }

  public static final class SignSagaRepo implements AgreementSignSagaRepository {
    public final Map<String, AgreementSignSaga> rows = new LinkedHashMap<>();
    @Override public void create(AgreementSignSaga s) { rows.put(s.tenantId() + ":" + s.requestId(), s); }
    @Override public void save(AgreementSignSaga s) { rows.put(s.tenantId() + ":" + s.requestId(), s); }
    @Override public Optional<AgreementSignSaga> findByRequestId(long tenantId, String requestId) {
      return Optional.ofNullable(rows.get(tenantId + ":" + requestId));
    }
    @Override public Optional<AgreementSignSaga> findByAgreementId(long tenantId, long agreementId) {
      return rows.values().stream()
          .filter(s -> s.tenantId() == tenantId && s.agreementId() == agreementId).findFirst();
    }
  }

  public static final class TransferSagaRepo implements ResourceTransferSagaRepository {
    final Map<Long, ResourceTransferSaga> rows = new LinkedHashMap<>();
    @Override public void create(ResourceTransferSaga s) { rows.put(s.transferId(), s); }
    @Override public void save(ResourceTransferSaga s) { rows.put(s.transferId(), s); }
    @Override public Optional<ResourceTransferSaga> findByTransferId(long tenantId, long transferId) {
      ResourceTransferSaga s = rows.get(transferId);
      return s != null && s.tenantId() == tenantId ? Optional.of(s) : Optional.empty();
    }
  }
}
