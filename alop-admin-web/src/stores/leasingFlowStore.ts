import { create } from 'zustand';

export interface LeasingFlowState {
  assetId: string;
  assetCode: string;
  assetStatus: '' | 'DRAFT' | 'ACTIVE';
  resourceUnitId: string;
  resourceCode: string;
  leadNo: string;
  customerId: string;
  customerName: string;
  reservationId: string;
  reservationNo: string;
  reservationStatus: '' | 'HELD' | 'CONFIRMED' | 'CONVERTED' | 'CANCELLED';
  agreementId: string;
  agreementNo: string;
  agreementStatus: '' | 'DRAFT' | 'APPROVING' | 'SIGNED' | 'EFFECTIVE' | 'EXPIRED' | 'TERMINATED' | 'CLOSED';
  setAssetDraft: (assetId: string, assetCode: string) => void;
  setAssetActive: (assetId: string) => void;
  setResourceUnit: (resourceUnitId: string, resourceCode: string) => void;
  setLead: (leadNo: string) => void;
  setCustomer: (customerId: string, customerName: string) => void;
  setReservation: (
    reservationId: string,
    reservationNo: string,
    status: 'HELD' | 'CONFIRMED' | 'CONVERTED' | 'CANCELLED'
  ) => void;
  setAgreement: (
    agreementId: string,
    agreementNo: string,
    status: 'DRAFT' | 'APPROVING' | 'SIGNED' | 'EFFECTIVE' | 'EXPIRED' | 'TERMINATED' | 'CLOSED'
  ) => void;
  resetFlow: () => void;
}

const INITIAL_STATE = {
  assetId: '',
  assetCode: '',
  assetStatus: '' as const,
  resourceUnitId: '',
  resourceCode: '',
  leadNo: '',
  customerId: '',
  customerName: '',
  reservationId: '',
  reservationNo: '',
  reservationStatus: '' as const,
  agreementId: '',
  agreementNo: '',
  agreementStatus: '' as const,
};

export const useLeasingFlowStore = create<LeasingFlowState>((set) => ({
  ...INITIAL_STATE,
  setAssetDraft: (assetId, assetCode) => set({ assetId, assetCode, assetStatus: 'DRAFT' }),
  setAssetActive: (assetId) => set((s) => ({ assetId: assetId || s.assetId, assetStatus: 'ACTIVE' })),
  setResourceUnit: (resourceUnitId, resourceCode) => set({ resourceUnitId, resourceCode }),
  setLead: (leadNo) => set({ leadNo }),
  setCustomer: (customerId, customerName) => set({ customerId, customerName }),
  setReservation: (reservationId, reservationNo, reservationStatus) =>
    set((s) => ({
      reservationId: reservationId || s.reservationId,
      reservationNo: reservationNo || s.reservationNo,
      reservationStatus,
    })),
  setAgreement: (agreementId, agreementNo, agreementStatus) =>
    set((s) => ({
      agreementId: agreementId || s.agreementId,
      agreementNo: agreementNo || s.agreementNo,
      agreementStatus,
    })),
  resetFlow: () => set(INITIAL_STATE),
}));
