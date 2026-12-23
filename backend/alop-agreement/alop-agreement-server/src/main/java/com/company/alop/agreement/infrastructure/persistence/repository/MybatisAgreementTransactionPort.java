package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.application.handler.AgreementTransactionPort;
import java.util.Objects;
import java.util.function.Supplier;

/** Adapts the shared MyBatis session support to the application transaction boundary port. */
public class MybatisAgreementTransactionPort implements AgreementTransactionPort {

  private final MybatisAgreementSessionSupport support;

  public MybatisAgreementTransactionPort(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public <T> T inTransaction(Supplier<T> work) {
    return support.inTransaction(work);
  }
}
