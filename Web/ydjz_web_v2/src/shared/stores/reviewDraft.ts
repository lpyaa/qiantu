import {shallowRef} from 'vue'
export type ReviewDraft={income:number;budget?:number;saving?:number;floor?:number;advice?:string;month:string}
export const reviewDraft=shallowRef<ReviewDraft>()
