// 使用本机 Chrome 和隔离的内存 API 验证界面，不连接用户的数据库。
import { createServer } from 'node:http'
import { readFile, mkdir, writeFile } from 'node:fs/promises'
import { resolve, extname, join } from 'node:path'
import { spawn } from 'node:child_process'
import assert from 'node:assert/strict'
const out = resolve('../../docs/decision-square-validation')
await mkdir(out,{recursive:true})
const dist=resolve('dist'), port=19237, debug=19238
let data=[{id:'fixture-approval',author:'小满',mine:false,title:'想换一把人体工学椅',item:'人体工学椅',reason:'每天学习超过八小时，希望改善坐姿。旧椅子腰部支撑不足，预算控制在一千元以内。',alternative:'考虑过加腰垫，但旧椅子的高度也不太合适。',type:'APPROVAL',rule:'TIME',hours:24,quota:5,currency:'CNY',price:899,tags:['学习','家居'],images:[],options:[],draft:false,createdAt:Date.now()-360000,deadline:Date.now()+86400000,closed:false,result:'进行中',myChoice:'',responses:[{author:'阿布',choice:'YES',note:'健康相关支出值得考虑，建议先去实体店试坐。',time:Date.now()-60000}],comments:[]},{id:'fixture-poll',author:'小北',mine:false,title:'通勤耳机，降噪和舒适度怎么选？',item:'',reason:'每天通勤一小时，预算不超过一千元，更看重佩戴舒适和续航。',alternative:'',type:'POLL',rule:'QUOTA',hours:24,quota:5,currency:'CNY',price:null,tags:['数码','生活'],images:[],options:[{label:'头戴式降噪耳机',price:799},{label:'入耳式无线耳机',price:599},{label:'继续用旧耳机',price:0}],draft:false,createdAt:Date.now()-720000,deadline:Date.now()+86400000,closed:false,result:'进行中',myChoice:'',responses:[{author:'阿布',choice:'0',note:'',time:Date.now()},{author:'小麦',choice:'1',note:'',time:Date.now()}],comments:[]}]
const mime={'.html':'text/html','.js':'text/javascript','.css':'text/css','.png':'image/png','.ico':'image/x-icon','.svg':'image/svg+xml'}
const server=createServer(async(req,res)=>{
 try{
  const url=new URL(req.url,'http://localhost')
  if(url.pathname.startsWith('/api/')||url.pathname.startsWith('/ai/')){
   let body='';for await(const chunk of req)body+=chunk
   const input=body?JSON.parse(body):{},path=url.pathname
   let value=[]
   if(path==='/api/decision/identity'){value={token:'1'.repeat(64),nickname:'理性消费者'}}
   else if(path==='/api/decision/posts' && req.method==='GET')value=data
   else if(path==='/api/decision/posts' && req.method==='POST'){value={...input,id:crypto.randomUUID(),mine:true,author:'理性消费者',createdAt:Date.now(),deadline:Date.now()+86400000,closed:false,result:'进行中',myChoice:'',responses:[],comments:[]};data.unshift(value)}
   else if(path.startsWith('/api/decision/posts/')){
    const parts=path.split('/'),p=data.find(p=>p.id===parts[4]);assert.ok(p)
    if(req.method==='PUT'){Object.assign(p,input);value=p}
    else if(parts[5]==='responses'){p.myChoice=input.choice;p.responses.push({author:'理性消费者',choice:input.choice,note:input.note,time:Date.now()});value=p}
    else if(parts[5]==='comments'){p.comments.push({author:'理性消费者',text:input.text,time:Date.now()});value=p}
    else if(req.method==='DELETE'){data=data.filter(x=>x!==p);value=null}
   }
   res.writeHead(200,{'Content-Type':'application/json'});res.end(JSON.stringify({code:0,msg:'Success',data:value}));return
  }
  let file=url.pathname==='/'||!extname(url.pathname)?(url.searchParams.has('mobile')?'mobile.html':'index.html'):url.pathname.slice(1)
  if(file.includes('..'))throw Error('bad path')
  res.writeHead(200,{'Content-Type':mime[extname(file)]||'application/octet-stream'});res.end(await readFile(join(dist,file)))
 }catch(e){res.writeHead(500);res.end(String(e))}
})
await new Promise(r=>server.listen(port,'127.0.0.1',r))
const chrome=spawn('C:/Program Files/Google/Chrome/Application/chrome.exe',['--headless=new','--no-first-run','--no-default-browser-check','--disable-gpu','--remote-allow-origins=*','--remote-debugging-port='+debug,'--user-data-dir='+join(out,'chrome-test-profile'),'about:blank'],{windowsHide:true,stdio:'ignore'})
let ws, seq=0;const pending=new Map()
const sleep=ms=>new Promise(r=>setTimeout(r,ms))
async function command(method,params={}){return new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}))})}
async function evaluate(expression){const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error(r.exceptionDetails.text+': '+JSON.stringify(r.exceptionDetails.exception));return r.result.value}
async function wait(expression){for(let i=0;i<80;i++){if(await evaluate(expression))return;await sleep(100)}throw Error('Timed out: '+expression)}
async function clickText(text){await evaluate(`(()=>{const b=[...document.querySelectorAll('button')].find(b=>b.textContent.trim()===${JSON.stringify(text)});if(!b)throw Error('button missing');b.click()})()`)}
async function fill(selector,value){await evaluate(`(()=>{const e=document.querySelector(${JSON.stringify(selector)});if(!e)throw Error('field missing');e.value=${JSON.stringify(value)};e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}))})()`)}
async function screenshot(name){const r=await command('Page.captureScreenshot',{format:'png',captureBeyondViewport:false});await writeFile(join(out,name+'.png'),Buffer.from(r.data,'base64'))}
try{
 let targets
 for(let i=0;i<100;i++){try{targets=await(await fetch('http://127.0.0.1:'+debug+'/json')).json();break}catch{await sleep(100)}}
 assert.ok(targets?.length,'Chrome debugging endpoint unavailable')
 ws=new WebSocket(targets[0].webSocketDebuggerUrl);await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j})
 ws.onmessage=e=>{const msg=JSON.parse(e.data);if(msg.id){const p=pending.get(msg.id);pending.delete(msg.id);msg.error?p?.reject(Error(JSON.stringify(msg.error))):p?.resolve(msg.result)}}
 await command('Page.enable');await command('Runtime.enable')
 await command('Emulation.setDeviceMetricsOverride',{width:1440,height:1050,deviceScaleFactor:1,mobile:false})
 await command('Page.navigate',{url:'http://127.0.0.1:'+port+'/decision-square'})
 await wait(`document.querySelectorAll('.post-card').length===2`)
 assert.equal(await evaluate('document.documentElement.scrollWidth<=innerWidth'),true,'desktop horizontal overflow')
 await screenshot('desktop')
 await evaluate(`document.querySelector('.approve').click()`)
 await wait(`document.querySelector('.decision-state').textContent.includes('已提交通过意见')`)
 await evaluate(`document.querySelector('.post-footer button').click()`)
 await fill('.comment-form input','建议先试坐再买。')
 await evaluate(`document.querySelector('.comment-form').dispatchEvent(new Event('submit',{bubbles:true,cancelable:true}))`)
 await wait(`document.querySelector('.discussion').textContent.includes('建议先试坐再买。')`)
 await evaluate(`document.querySelectorAll('.poll-options button')[1].click()`)
 await wait(`document.querySelector('.your-vote')`)
 assert.equal(await evaluate(`document.querySelectorAll('.poll-options button.chosen').length`),1)
 assert.equal(await evaluate(`document.querySelectorAll('.poll-options button')[1].disabled`),true)
 await clickText('发起决策');await wait(`document.querySelector('.decision-composer input')`)
 await fill('.decision-composer input[maxlength="80"]','机械键盘')
 await fill('.decision-composer input[type="number"]','299')
 await fill('.decision-composer textarea','旧键盘按键损坏，学习和编程使用。')
 await evaluate(`document.querySelectorAll('.tag-grid button')[5].click()`)
 await clickText('存草稿');await wait(`document.querySelector('.feed-top h2').textContent==='草稿箱' && document.querySelector('.draft-actions')`)
 await clickText('继续编辑');await wait(`document.querySelector('.decision-composer input')`)
 assert.equal(await evaluate(`document.querySelector('.decision-composer input[maxlength="80"]').value`),'机械键盘')
 await clickText('提交审批');await wait(`document.querySelector('.feed-top h2').textContent==='我提交的' && document.querySelector('.post-card h3').textContent==='机械键盘'`)
 await clickText('发起决策');await wait(`document.querySelector('.decision-composer input')`)
 await evaluate(`document.querySelectorAll('.segmented button')[1].click()`);await sleep(100)
 await fill('.decision-composer input[maxlength="80"]','两款背包选哪个？')
 await fill('input[aria-label="选项1"]','轻便款')
 await fill('input[aria-label="选项2"]','大容量款')
 await fill('.decision-composer textarea','轻便款更轻，但大容量款能放电脑，想听听大家建议。')
 await evaluate(`document.querySelectorAll('.tag-grid button')[1].click()`)
 await clickText('发布投票');await wait(`document.querySelector('.post-card h3').textContent==='两款背包选哪个？'`)
 await command('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true})
 await command('Page.navigate',{url:'http://127.0.0.1:'+port+'/decision-square?mobile'})
 await wait(`document.querySelectorAll('.post-card').length>=2 && document.querySelector('.tabbar-wrapper')`)
 assert.equal(await evaluate('document.documentElement.scrollWidth<=innerWidth'),true,'mobile horizontal overflow')
 await screenshot('mobile')
 await clickText('发起决策');await wait(`document.querySelector('.decision-composer input')`)
 await sleep(500);await screenshot('mobile-composer')
 assert.equal(await evaluate(`document.querySelector('.decision-composer').getBoundingClientRect().right<=innerWidth`),true,'mobile dialog overflow')
 await command('Emulation.setEmulatedMedia',{features:[{name:'prefers-color-scheme',value:'dark'}]})
 await evaluate(`document.documentElement.classList.add('dark')`)
 await sleep(350);await screenshot('mobile-dark-composer')
 await writeFile(join(out,'ui-results.json'),JSON.stringify({passed:true,checks:['desktop layout','approval submission','comment submission','vote percentage and duplicate disable','save and reopen draft','publish draft','publish multi-option poll','390px mobile layout','mobile composer','dark composer']},null,2))
 console.log('PASS: 10 UI flow/layout checks with isolated mock API; screenshots saved in docs/decision-square-validation')
}finally{try{if(ws?.readyState===1)await command('Browser.close')}catch{}ws?.close();chrome.kill();server.close()}



