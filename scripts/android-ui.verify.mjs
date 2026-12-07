// Real shipped HTML/JS/CSS with a synthetic native bridge. No campus services are contacted.
import {readFile,writeFile,mkdir} from 'node:fs/promises';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
import {spawn} from 'node:child_process';
import assert from 'node:assert/strict';
const out = resolve('build/android-ui-integration'); await mkdir(out,{recursive:true});
const chrome = process.env.CHROME_PATH || (process.platform === 'win32' ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : 'google-chrome');
const port = 9341;
const child = spawn(chrome,['--headless=new','--no-first-run','--no-default-browser-check',`--remote-debugging-port=${port}`,`--user-data-dir=${out}/browser-profile`,'about:blank'],{windowsHide:true,stdio:['ignore','ignore','pipe']});
let chromeLog='';
child.stderr.on('data', chunk=>{chromeLog=(chromeLog+chunk.toString()).slice(-16000);});
const pause = ms => new Promise(r=>setTimeout(r,ms));
let launchError; child.on('error', e=>{launchError=e;});
let ws, send, evaluate;
const errors=[], failures=[], checks=[];
let layoutChecks=0;
try {
  let targets;
  const launchDeadline=Date.now()+30000;
  while(Date.now()<launchDeadline) {
    if(launchError) throw launchError;
    if(child.exitCode!==null || child.signalCode!==null) throw Error(`Dedicated Chrome exited (${child.exitCode ?? child.signalCode}): ${chromeLog}`);
    try {
      targets=await (await fetch(`http://127.0.0.1:${port}/json`,{signal:AbortSignal.timeout(1000)})).json();
      if(targets.some(t=>t.type==='page')) break;
    } catch {}
    await pause(100);
  }
  assert.ok(targets?.some(t=>t.type==='page'),`Dedicated Chrome failed to start within 30 seconds: ${chromeLog}`);
  ws = new WebSocket(targets.find(t=>t.type==='page').webSocketDebuggerUrl);
  await new Promise(r=>ws.addEventListener('open',r,{once:true}));
  let seq=0; const pending = new Map();
  ws.addEventListener('message', e=>{ const m=JSON.parse(e.data); if(m.id) { const p=pending.get(m.id); pending.delete(m.id); m.error?p.reject(m.error):p.resolve(m.result); } if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text); });
  send=(method,params={})=>new Promise((resolve,reject)=>{const id=++seq;pending.set(id,{resolve,reject});ws.send(JSON.stringify({id,method,params}));});
  evaluate=async expression=>{const r=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true}); if(r.exceptionDetails)throw Error(r.exceptionDetails.exception?.description||r.exceptionDetails.text); return r.result.value;};
  const wait=async expression=>{for(let i=0;i<100;i++){if(await evaluate(expression))return;await pause(30);}throw Error('Timed out: '+expression);};
  const click=async selector=>{await wait(`!!document.querySelector(${JSON.stringify(selector)})`);await evaluate(`document.querySelector(${JSON.stringify(selector)}).click()`);await pause(60);};
  const input=async(selector,value)=>evaluate(`(()=>{const n=document.querySelector(${JSON.stringify(selector)});n.value=${JSON.stringify(value)};n.dispatchEvent(new Event('input',{bubbles:true}));})()`);
  const tab=async name=>{await evaluate(`window.__setTab(${JSON.stringify(name)})`);await pause(100);};
  const has=async text=>evaluate(`document.getElementById('page').textContent.includes(${JSON.stringify(text)})`);
  const check=async(name,run)=>{await run();checks.push(name);console.log('PASS '+name);};
  const layout=async name=>{
    await pause(30);
    const dimensions=await evaluate(`({page:[page.clientWidth,page.scrollWidth],body:[innerWidth,document.documentElement.scrollWidth]})`);
    layoutChecks++;
    if(dimensions.page[1]>dimensions.page[0]+1 || dimensions.body[1]>dimensions.body[0]+1)failures.push({name,...dimensions});
  };
  const screenshot=async name=>{const r=await send('Page.captureScreenshot',{format:'png'});await writeFile(resolve(out,name+'.png'),Buffer.from(r.data,'base64'));};
  await send('Runtime.enable'); await send('Page.enable');
  await send('Page.addScriptToEvaluateOnNewDocument',{source:await readFile('scripts/android-ui.fixture.js','utf8')});
  await send('Page.navigate',{url:pathToFileURL(resolve('app/src/main/assets/web/index.html')).href});
  await wait("!!document.querySelector('.wkbar')");
  for (const width of [360,390,430]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:true});
    for (const name of ['schedule','study','workbench','services','me']) {
      await tab(name); await layout(name+'-'+width);
      if (width===390) await screenshot(name);
    }
  }
  await check('schedule hero details, weekend coordinates and add-course entry',async()=>{
    await tab('schedule'); await click('.schedule-hero');
    assert.ok(await evaluate("!!document.querySelector('#closeSheet')"));
    await click('#closeSheet'); await click('.schedule-days button:last-child');
    assert.ok(await has('大学英语'));
    assert.equal(await evaluate("document.querySelector('.blk').style.gridColumn"),'2');
    await evaluate("Array.from(document.querySelectorAll('.cell')).find(c=>c.dataset.d==='6' && c.dataset.p==='3').dispatchEvent(new Event('dblclick',{bubbles:true}))");
    assert.equal(await evaluate("document.querySelector('#acDay').value"),'6'); await click('#acCancel');
    await click('#scheduleAdd'); assert.ok(await evaluate("!!document.querySelector('#acDay')")); await click('#acCancel');
    await click('.schedule-days button:first-child'); assert.ok(!await has('大学英语'));
  });
  await check('school data, source and local homework are distinct', async()=>{
    await tab('schedule'); assert.ok(await has('高等数学')); assert.ok(await has('正方教务'));
    await click('#nextW'); await click('#prevW'); await tab('study');
    assert.ok(await has('手动作业')); assert.ok(await has('阅读报告'));
    await click('[data-s="grades"]'); assert.ok(await has('3.56')); assert.ok(await has('正方教务'));
    await click('[data-s="exams"]'); assert.ok(await has('高等数学')); assert.ok(await has('正方教务'));
  });
  await check('summary uses today while browsing other weeks and responds to time and manual courses',async()=>{
    await tab('schedule');
    const text = () => evaluate("document.querySelector('#courseSummary')?.textContent");
    assert.match(await text(), /下一节.*08:15.*高等数学.*A203/);
    await click('#nextW'); assert.match(await text(), /高等数学/);
    await evaluate("fixture.setTime('2026-09-07T09:05:00+08:00');document.dispatchEvent(new Event('visibilitychange'))");
    assert.match(await text(), /上课中.*09:40/);
    await evaluate("fixture.setTime('2026-09-08T07:30:00+08:00');document.dispatchEvent(new Event('visibilitychange'))");
    assert.equal(await text(), '今天没有课程');
    await evaluate("localStorage.setItem('custom_courses_v1', JSON.stringify([{courseName:'手动课',weekday:2,start:3,end:3,weeks:[1],classroom:'B101'}]));document.dispatchEvent(new Event('visibilitychange'))");
    assert.match(await text(), /下一节.*10:00.*手动课.*B101/);
    await evaluate("fixture.setTime('2026-09-08T18:00:00+08:00');document.dispatchEvent(new Event('visibilitychange'))");
    assert.equal(await text(), '今日课程已结束');
    await evaluate("fixture.data['/status'].termConfirmed=false"); await click('#btnRefresh');
    await wait("!document.querySelector('#courseSummary')"); assert.ok(await has('学期尚未确认'));
    await evaluate("fixture.setTime('2026-09-07T07:30:00+08:00');fixture.data['/status'].termConfirmed=true;localStorage.removeItem('custom_courses_v1')");
    await click('#btnRefresh');
  });
  await check('partial and failed homework never look complete; retry replaces stale rows once',async()=>{
    await tab('study'); await click('[data-s="cx"]');
    await evaluate("fixture.data['/cxWorks']={courseCount:12,readCourses:10,items:[{course:'英语',title:'听力练习',status:'未交',stale:true}]}");
    await click('#cxRefresh'); assert.ok(await has('10/12')); assert.ok(await has('上次结果'));
    await evaluate("fixture.fail['/cxWorks']='network'"); await click('#cxRefresh');
    assert.ok(await has('听力练习')); assert.ok(await has('同步失败'));
    await evaluate("delete fixture.fail['/cxWorks'];fixture.data['/cxWorks']={courseCount:12,readCourses:0,items:[]}");
    await click('#cxRefresh'); assert.ok(await has('作业未同步')); assert.ok(!await has('没有待办'));
    await evaluate("fixture.data['/cxWorks'].readCourses=12"); await click('#cxRefresh');
    assert.ok(await has('没有待办')); assert.ok(!await has('上次结果'));
    assert.equal(await evaluate("document.querySelectorAll('#cxSec').length"),1);
    assert.equal(await evaluate("fixture.calls.filter(c=>c.route==='/cxWorks').at(-1).args.refresh"),true);
  });
  const card = n => '.service-card:nth-child('+n+')';
  const displayed = () => evaluate("document.querySelector('#page').innerText");
  await check('balances, meter units and water orders retain their own source',async()=>{
    await tab('services');
    const text=await displayed();
    for (const expected of ['趣智','86.50 元','测试楼 503','42.60 元','42.60 度','U净','2.0 L','3 笔订单','估算']) assert.ok(text.includes(expected),expected);
    await click(card(1)+' footer button'); assert.ok(await has('用水明细')); await click('#backBtn');
    await click(card(3)+' footer button'); assert.ok(await has('用水明细')); await click('#backBtn');
    await click(card(2)+' footer button'); assert.ok(await has('测试楼 503')); await click('#backBtn');
  });
  await check('amount privacy persists when navigating and refreshing',async()=>{
    await click('#privacy'); await tab('schedule'); await tab('services');
    await click(card(1)+' .refresh'); const text=await displayed();
    assert.ok(!text.includes('86.50')); assert.ok(!text.includes('测试楼 503'));
    await click('#privacy'); assert.ok((await displayed()).includes('86.50'));
  });
  await check('network failure preserves last reading and auth failure clears it',async()=>{
    await evaluate("fixture.fail['/qzBills']='network'"); await click(card(1)+' .refresh');
    assert.ok((await displayed()).includes('上次结果')); assert.ok(await has('86.50'));
    await evaluate("fixture.fail['/qzBills']='auth'"); await click(card(1)+' footer button');
    assert.ok(!(await displayed()).includes('86.50')); assert.ok(await has('重新登录'));
    await evaluate("delete fixture.fail['/qzBills']");
  });
  await check('unbound, no room, zero and missing data stay distinct',async()=>{
    await evaluate("fixture.data['/qzBills'].wallet=0;fixture.data['/ujingStatus'].bound=false;fixture.data['/yxyBalance']={needRoom:true}");
    await tab('services'); assert.ok(await has('0 元')); assert.ok(await has('待选寝室')); assert.ok(await has('未绑定'));
    await evaluate("delete fixture.data['/qzBills'].wallet"); await click(card(1)+' .refresh');
    assert.equal(await evaluate("document.querySelector('.service-value').textContent"),'—');
    await click(card(3)+' footer button'); await input('#ujPhone','13800000000'); await click('#ujSms');
    assert.ok(await evaluate("fixture.calls.some(c=>c.route==='/ujingSendSms')")); assert.ok(await evaluate("document.querySelector('#ujSms').disabled"));
  });
  assert.deepEqual(await evaluate('fixture.unexpected'),[],'Unknown native routes in test fixture');
  assert.deepEqual(await evaluate('fixture.network'),[],'Unexpected external network request');
  assert.deepEqual(errors,[],'Uncaught browser errors'); assert.deepEqual(failures,[],'Layout overflow');
} catch(e) { failures.push({error:String(e),stack:e.stack}); console.error(e); if(evaluate)console.error('PAGE',await evaluate(`document.querySelector('#page')?.textContent`).catch(()=>'')); process.exitCode=1; }
finally {
  await writeFile(resolve(out,'chrome.log'),chromeLog);
  const report={checks,layoutChecks,errors,failures}; await writeFile(resolve(out,'verification.json'),JSON.stringify(report,null,2)); console.log(JSON.stringify(report,null,2));
  if(send)await send('Browser.close').catch(()=>{}); ws?.close(); child.kill();
}
