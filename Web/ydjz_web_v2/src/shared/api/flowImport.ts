import {notifyFlowChanged} from '../utils/flow-details'
import { getRequest } from './request'
import type { ApiResponse } from '../types'

export interface FlowImportRow {
  rowNo: number
  externalTxnId?: string
  occurredAt: string
  direction: 'INCOME' | 'EXPENSE'
  money: string
  merchant?: string
  category?: string
  accountName?: string
  note?: string
  fingerprint: string
  duplicate: boolean
  valid: boolean
  error?: string
  selected: boolean
  actionId?: number
  typeId?: number
  accountId?: number
}

export interface FlowImportPreview {
  sourceType: string
  fileName: string
  fileHash: string
  totalCount: number
  validCount: number
  duplicateCount: number
  rows: FlowImportRow[]
}

export interface FlowImportConfirmResult {
  batchId: number
  importedCount: number
  duplicateCount: number
  skippedCount: number
}

export interface FlowImportBatch {
  id: number
  sourceType: string
  fileName: string
  status: 'COMMITTED' | 'ROLLED_BACK'
  totalCount: number
  importedCount: number
  duplicateCount: number
  createdAt: string
  rolledBackAt?: string
}

export const flowImportApi = {
  preview(file: File) {
    const form = new FormData()
    form.append('file', file)
    return getRequest().post<ApiResponse<FlowImportPreview>>('/flow-import/preview', form)
  },
  confirm(payload: {
    sourceType: string
    fileName: string
    fileHash: string
    expenseActionId: number
    incomeActionId: number
    expenseTypeId: number
    incomeTypeId: number
    accountId?: number
    rows: FlowImportRow[]
  }) {
    return getRequest().post<ApiResponse<FlowImportConfirmResult>>('/flow-import/confirm', payload).then(response=>{if(response.data.code===0)notifyFlowChanged();return response})
  },
  batches() {
    return getRequest().get<ApiResponse<FlowImportBatch[]>>('/flow-import/batches')
  },
  rollback(id: number) {
    return getRequest().post<ApiResponse<number>>(`/flow-import/batches/${id}/rollback`).then(response=>{if(response.data.code===0)notifyFlowChanged();return response})
  },
}
