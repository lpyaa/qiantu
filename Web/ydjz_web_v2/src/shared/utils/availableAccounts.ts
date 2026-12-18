import type { HomeAccount } from '../api/home'
import { cents } from './coach.ts'

export function availableAccounts(accounts: HomeAccount[], include: Record<string,boolean> = {}) {
  return accounts.map(a => {
    const amount=cents(a.accountAsset)-Math.max(0,cents(a.exemptAsset))
    const selectable=a.accountType!==1 && amount>0 && Number.isSafeInteger(amount)
    const liquid=!/定期|基金|股票|证券|理财|投资|房产|应急|冻结|公积金|养老金|存单|信用卡|贷款/.test(a.accountName)
    return {id:a.id,name:a.accountName,amount,selectable,used:selectable&&(include[a.id]??liquid)}
  })
}
