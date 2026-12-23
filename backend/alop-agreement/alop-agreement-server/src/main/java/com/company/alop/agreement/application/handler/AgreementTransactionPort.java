package com.company.alop.agreement.application.handler;

import java.util.function.Supplier;

/** Application transaction boundary abstraction; production implementation uses one SqlSession. */
@FunctionalInterface
public interface AgreementTransactionPort {

  <T> T inTransaction(Supplier<T> work);

  static AgreementTransactionPort direct() {
    return new AgreementTransactionPort() {
      @Override
      public <T> T inTransaction(Supplier<T> work) {
        return work.get();
      }
    };
  }
}
