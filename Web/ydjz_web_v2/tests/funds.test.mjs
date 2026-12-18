import assert from 'node:assert/strict'
import {test} from 'node:test'
import {period,stats} from '../src/shared/utils/funds.ts'
const pts=[['2026-01-01',1,50],['2026-01-02',1.1,10],['2026-01-03',0.88,-20],['2026-01-04',1.1,25]]
test('回撤取先峰后谷，起始日涨幅不进入收益',()=>{
 const s=stats(pts,false)
 assert.ok(Math.abs(s.drawdown-20)<1e-8 && Math.abs(s.growth-10)<1e-8)
 assert.deepEqual([s.high,s.low],['2026-01-02','2026-01-03'])
 assert.ok(Math.abs(s.vol-Math.sqrt(252*0.0525)*100)<1e-8)
})
test('不以分红导致的原始净值下跌计算亏损',()=>{
 const s=stats([['a',2,null],['b',1,0]],false)
 assert.equal(s.drawdown,0);assert.equal(s.vol,null)
 assert.equal(stats([['a',2,0],['b',1,null]],false),null)
})
test('同区间比较保留中间各自的披露日，缺少交集不比较',()=>{
 assert.deepEqual(period([{points:pts},{points:[pts[0],pts[2]]}],30).map(a=>a.length),[3,2])
 assert.deepEqual(period([{points:pts},{points:[pts[0]]}],30),[])
})
test('货币基金只展示万份收益序列，不伪造净值风险值',()=>{
 const s=stats(pts,true)
 assert.deepEqual(s.curve,[1,1.1,0.88,1.1])
 assert.equal(s.drawdown,null);assert.equal(s.vol,null)
})
import {matchFunds} from '../src/shared/utils/funds.ts'
const sample={code:'123456',name:'样本',category:'债券型-中短债',rating:'中低风险',money:false,
 minimum:10,status:'开放申购 开放赎回',fees:{销售服务费率:0.1},points:Array.from({length:60},(_,i)=>[String(i),1,i===5?-2:0])}
test('风险标签、起购金额、交易状态、历史缺失和现金限制均参与筛选',()=>{
 const run=(patch={},risk='moderate',limit=10000)=>matchFunds([{...sample,...patch}],'bond',risk,limit)
 assert.equal(run()[0].loss,200)
 for(const bad of [{rating:'未知'},{rating:'中高风险'},{minimum:null},{minimum:101},{stale:true},{status:'暂停申购 开放赎回'},{points:pts},{fees:{}}])assert.equal(run(bad).length,0)
 assert.equal(run({},'small').length,0)
 assert.equal(run({},'moderate',0).length,0)
 assert.equal(matchFunds([sample],'bond','moderate',10000,199).length,0)
 assert.equal(matchFunds([sample],'bond','moderate',10000,200).length,1)
})
test('不按收益追涨，优先较小的历史回撤；货币基金不伪造历史跌幅',()=>{
 const other={...sample,code:'987654',points:sample.points.map(([d,v])=>[d,v,0])}
 assert.equal(matchFunds([sample,other],'bond','moderate',10000)[0].item.code,'987654')
 assert.equal(matchFunds([{...sample,money:true,rating:'低风险',category:'货币型-普通货币'}],'money','small',10000)[0].loss,null)
})
import {rankFunds} from '../src/shared/utils/funds.ts'
const prefs={kinds:['index','bond','money'],risk:'large',horizon:'long',limit:50000,cap:null,preference:'auto'}
const universe=Array.from({length:12},(_,i)=>({...sample,kind:'bond',code:String(111111+i),name:'超短债'+i+'A',
 fees:{管理费率:0.2,托管费率:0.1,销售服务费率:(12-i)/10}}))
test('第十二只费率更低可排第一，顺序与来源无关，A/C 评分后只保留一个',()=>{
 const list=[...universe,{...universe[0],code:'999999',name:'超短债11C'}]
 const ranked=rankFunds(list,prefs)
 assert.equal(ranked.length,12)
 assert.equal(ranked[0].item.code,universe[11].code)
 assert.deepEqual(rankFunds(list.reverse(),prefs).map(x=>x.item.code),ranked.map(x=>x.item.code))
 assert.ok(ranked.every((r,i)=>r.score<=100&&(!i||r.score<=ranked[i-1].score)))
})
test('不同资金用途改变综合排序，费用不全不入榜，损失上限始终生效',()=>{
 const stock={...universe[11],kind:'index',name:'沪深300联接A',rating:'中高风险',category:'指数型-股票'}
 const cash={...universe[11],kind:'money',name:'货币A',rating:'低风险',category:'货币型-普通货币',money:true}
 const items=[stock,cash,...universe]
 assert.equal(rankFunds(items,prefs)[0].kind,'index')
 assert.equal(rankFunds(items,{...prefs,preference:'liquid'})[0].kind,'money')
 assert.equal(rankFunds(items,{...prefs,risk:'small'}).length,1)
 assert.equal(rankFunds(items,{...prefs,cap:999}).length,1)
 assert.equal(rankFunds([{...stock,fees:{销售服务费率:0}}],prefs).length,0)
})
