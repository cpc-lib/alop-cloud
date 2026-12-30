import { apiRequest } from '@/api/client';

export interface SaleSubscriptionView {
  id: number;
  subscriptionNo: string;
  status: string;
  version: number;
}

export interface SaleContractView {
  id: number;
  contractNo: string;
  status: string;
  version: number;
}

export interface SaleFilingView {
  id: number;
  filingRequestNo: string;
  govFilingNo?: string;
  status: string;
  version: number;
}

export interface SaleAreaSettlementView {
  id: number;
  settlementNo: string;
  diffArea: number;
  buyerPayableDiff: number;
  developerAbsorbedAmount: number;
  buyerCanCancel: boolean;
  status: string;
}

export interface SaleMilestoneView {
  id: number;
  contractId: number;
  milestoneSeq: number;
  milestoneType: string;
  dueDate: string;
  plannedAmount: number;
  paidAmount: number;
  escrowRequired: boolean;
  escrowAccountId?: number | null;
  status: string;
  version: number;
}

export interface SaleCommissionView {
  id: number;
  commissionNo: string;
  contractId: number;
  beneficiarySupplierId: number;
  grossCommission: number;
  clawbackAmount: number;
  triggerStage: string;
  status: string;
}

export function createSalePermit(payload: {
  assetId: number;
  permitNo: string;
  authority: string;
  approvedArea: number;
  approvedUnits: number;
  validFrom: string;
  validTo?: string;
}): Promise<{ id: number }> {
  return apiRequest('/api/admin/v1/sales/permits', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function createEscrowAccount(payload: {
  assetId: number;
  permitId: number;
  bankCode: string;
  bankName: string;
  accountCiphertext: string;
  accountMasked: string;
  accountType: string;
  capAmount: number;
}): Promise<{ id: number }> {
  return apiRequest('/api/admin/v1/sales/escrow-accounts', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function createSaleSubscription(payload: {
  permitId: number;
  assetId: number;
  customerId: number;
  deliveryMode: 'VACANT_DELIVERY' | 'WITH_EXISTING_LEASE';
  agreedTotalPrice: number;
  depositAmount: number;
  depositRule: 'CONVERTIBLE' | 'FORFEITABLE' | 'REFUNDABLE';
  expireAt: string;
  orgId?: number;
  teamId?: number;
  items: Array<{
    resourceUnitId: number;
    estimatedArea: number;
    listUnitPrice: number;
    agreedAmount: number;
  }>;
}): Promise<SaleSubscriptionView> {
  return apiRequest('/api/admin/v1/sales/subscriptions', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function confirmSaleSubscriptionDeposit(
  subscriptionId: number,
  payload: { paidAmount: number; version: number }
): Promise<{ id: number; status: string }> {
  return apiRequest(`/api/admin/v1/sales/subscriptions/${subscriptionId}/confirm-deposit`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function signSaleContract(payload: {
  subscriptionId: number;
  escrowAccountId: number;
  paymentMethod: 'FULL_CASH' | 'INSTALLMENT' | 'MORTGAGE';
  downPaymentRatio: number;
  landCostDeduction: number;
  plannedDeliveryDate: string;
}): Promise<SaleContractView> {
  return apiRequest('/api/admin/v1/sales/contracts/sign', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function submitOnlineFiling(
  contractId: number,
  payload: { provider: string; timeoutUnknown: boolean }
): Promise<SaleFilingView> {
  return apiRequest(`/api/admin/v1/sales/contracts/${contractId}/filing`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function confirmOnlineFiling(
  filingId: number,
  payload: { version: number; status: 'FILED' | 'REJECTED' | 'REVOKED'; govFilingNo?: string }
): Promise<SaleFilingView> {
  return apiRequest(`/api/admin/v1/sales/filings/${filingId}/confirm`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function settleSaleArea(
  contractId: number,
  payload: { measuredArea: number; rule: 'TIERED_3PCT' | 'EXACT_LINEAR'; excessRefundMultiplier: number }
): Promise<SaleAreaSettlementView> {
  return apiRequest(`/api/admin/v1/sales/contracts/${contractId}/area-settlements`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function completeTitleTransfer(
  contractId: number,
  payload: { deedTaxCleared: boolean; maintenanceFundCleared: boolean; certNo: string }
): Promise<{ id: number }> {
  return apiRequest(`/api/admin/v1/sales/contracts/${contractId}/title-transfer`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function applySaleCancellation(payload: {
  sourceType: 'SUBSCRIPTION' | 'CONTRACT';
  sourceId: number;
  reasonCode: string;
  refundableAmount: number;
  forfeitedDeposit: number;
  penaltyAmount: number;
}): Promise<{ id: number }> {
  return apiRequest('/api/admin/v1/sales/cancellations', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function approveSaleCancellation(cancelId: number, version: number): Promise<{ id: number; status: string }> {
  return apiRequest(`/api/admin/v1/sales/cancellations/${cancelId}/approve`, {
    method: 'POST',
    body: JSON.stringify({ version }),
  });
}

export function listSaleMilestones(contractId: number): Promise<{ items: SaleMilestoneView[] }> {
  return apiRequest(`/api/admin/v1/sales/contracts/${contractId}/milestones`, {
    method: 'GET',
  });
}

export function settleSaleMilestone(
  milestoneId: number,
  payload: { paidAmount: number; version: number }
): Promise<{ id: number; status: string }> {
  return apiRequest(`/api/admin/v1/sales/milestones/${milestoneId}/settle`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function recordSaleMortgage(
  contractId: number,
  payload: {
    bankCode: string;
    bankName: string;
    loanAmount: number;
    termMonths: number;
    escrowAccountId: number;
    status: 'APPROVED' | 'DISBURSED' | 'UNKNOWN';
  }
): Promise<{ id: number }> {
  return apiRequest(`/api/admin/v1/sales/contracts/${contractId}/mortgages`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function accrueSaleCommission(
  contractId: number,
  payload: {
    channelType: 'AGENCY' | 'INTERNAL';
    supplierId: number;
    baseAmount: number;
    rate: number;
    triggerStage: 'SIGNED' | 'FILED' | 'TITLE_TRANSFERRED';
    initialStatus?: 'ACCRUED' | 'ELIGIBLE';
  }
): Promise<SaleCommissionView> {
  return apiRequest(`/api/admin/v1/sales/contracts/${contractId}/commissions`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function markSaleCommissionEligible(
  commissionId: number,
  version: number
): Promise<{ id: number; status: string }> {
  return apiRequest(`/api/admin/v1/sales/commissions/${commissionId}/eligible`, {
    method: 'POST',
    body: JSON.stringify({ version }),
  });
}
