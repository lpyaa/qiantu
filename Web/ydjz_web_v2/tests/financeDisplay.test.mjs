import {test} from 'node:test'
import assert from 'node:assert/strict'
import {sections,matchArticle} from '../src/shared/utils/financeDisplay.ts'

test('月报去除未核实金额和孤立标题，保留同段行动',()=>{
 const result=sections('## 消费习惯\n餐饮500元。\n**优先调整**：减少1次外卖。预计省30元。\n备选方案\n建议下一步：调整',['消费习惯','优先调整','备选方案'],true)
 assert.deepEqual([...result],[['优先调整',['减少1次外卖。']]])
})
test('资讯四段支持标记和分行，保留原文引用',()=>{
 const labels=['披露事实','可能影响','风险情景','核验清单']
 const result=sections('【披露事实】原文【段落1】\n可能影响：事件 → 结果\n风险情景\n不确定\n核验清单：公告',labels)
 assert.deepEqual([...result.keys()],labels)
 assert.equal(result.get(labels[0])[0],'原文【段落1】')
})
test('基金主题优先直接关联，同分选较新文章，无匹配不猜测',()=>{
 const articles=['利率变动','货币基金公告','货币基金报告','超短债解读'].map((title,i)=>({title,summary:'',publishedAt:'2026-01-0'+(i+1)}))
 assert.equal(matchArticle(articles,['money']).article,articles[2])
 assert.equal(matchArticle(articles,['bond']).article,articles[3])
 assert.equal(matchArticle(articles,['index']),undefined)
})
