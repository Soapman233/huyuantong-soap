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
  await wait(`!!document.querySelector('#courseHero')`);
  for(const width of [360,390,430]) {
    await send('Emulation.setDeviceMetricsOverride',{width,height:900,deviceScaleFactor:1,mobile:true});
    for(const name of ['schedule','study','workbench','services','me']) { await tab(name); await layout(name+'-'+width); if(width===390)await screenshot(name); }
    await tab('me');
    for(const [selector,name] of [['#goAccounts','accounts'],['#goAddCourse','courses'],['#goTermSet','term'],['#goMsgSettings','reminders'],['#goPinWidget','widgets'],['#appearance','appearance']]) {
      await click(selector); await layout(name+'-'+width); if(width===390)await screenshot(name); await evaluate('window.__back()'); await pause(80);
    }
    await tab('services');
    for(const [selector,name] of [['#qzInline','bills'],['#ujingInline','water'],['#elecInline','utilities']]) {
      await click(selector); await layout(name+'-'+width); if(width===390)await screenshot(name); await evaluate('window.__back()'); await pause(80);
    }
  }
  await check('real timetable, weekend switch, 12 periods and escaped data',async()=>{
    await tab('schedule'); assert.equal(await evaluate(`document.querySelectorAll('.pcol').length`),12);
    assert.equal(await evaluate(`document.querySelectorAll('.blk').length`),2);
    assert.equal(await evaluate(`document.querySelector('#courseHero h2').textContent`),'高等数学 <测试>');
    await click('#weekends'); assert.equal(await evaluate(`document.querySelectorAll('.blk').length`),1);
    await click('#weekends'); assert.equal(await evaluate(`document.querySelectorAll('.blk').length`),2);
    await click('[data-view="today"]'); assert.equal(await evaluate(`document.querySelectorAll('.daily-list .row').length`),1); await layout('daily');
    await click('[data-view="week"]');
  });
  await check('system back closes a sheet before exiting; secondary back clears its state',async()=>{
    await click('#courseHero'); assert.ok(await evaluate(`!!document.querySelector('[role="dialog"]')`));
    await evaluate('window.__back()'); assert.equal(await evaluate(`document.querySelectorAll('.sheet-mask').length`),0); assert.equal(await evaluate('fixture.exits'),0);
    await click('#scheduleAdd'); await evaluate('window.__back()'); assert.ok(await has('课表'));
    await evaluate('window.__back()'); assert.equal(await evaluate('fixture.exits'),1);
  });
  await check('practice courses come from timetable data and never get fabricated periods',async()=>{
    await click('#practiceCourses'); assert.ok(await has('实习实践')); await layout('practice'); await click('.row');
    assert.ok(await evaluate(`document.querySelector('[role="dialog"]').textContent.includes('实习实践')`));
    await evaluate('window.__back();window.__back()');
  });
  await check('custom course save persists through the native bridge and retains notes',async()=>{
    await click('#scheduleAdd'); await input('#cmName','自定义测试'); await input('#cmNote','保留这条备注'); await click('#cmAdd');
    assert.ok(await evaluate(`fixture.data['/customCourses'].some(s=>s.courseName==='自定义测试' && s.note==='保留这条备注')`));
    await evaluate('window.__back()'); await click('.blk[aria-label^="自定义测试"]'); await input('#ecName','修改后的课程'); await click('#ecSave');
    assert.ok(await evaluate(`fixture.data['/customCourses'].some(s=>s.courseName==='修改后的课程' && s.note==='保留这条备注')`));
  });
  await check('delayed timetable refresh cannot replace an editing form',async()=>{
    await tab('schedule'); await evaluate(`fixture.hold['/timetable']=true`); await click('#btnRefresh'); await click('#scheduleAdd');
    await input('#cmName','未保存编辑'); await evaluate(`fixture.pending.splice(0).forEach(p=>p.deliver());fixture.hold['/timetable']=false`); await pause(100);
    assert.equal(await evaluate(`document.querySelector('#cmName').value`),'未保存编辑'); await evaluate('window.__back()');
  });
  await check('latest timetable result wins when responses arrive out of order',async()=>{
    await evaluate(`fixture.hold['/timetable']=true`); await click('#btnRefresh'); await click('#btnRefresh');
    await evaluate(`const old=fixture.pending.shift(),fresh=fixture.pending.shift();fresh.response.data.slots[0].courseName='新课表';fresh.deliver();old.response.data.slots[0].courseName='旧课表';old.deliver();fixture.hold['/timetable']=false`); await pause(100);
    assert.ok(await has('新课表')); assert.ok(!await has('旧课表'));
  });
  await check('timetable failure retains cached courses and explains failure',async()=>{
    await evaluate(`fixture.fail['/timetable']='network'`); await click('#btnRefresh'); assert.ok(await has('上次读取')); assert.ok(await has('新课表')); await evaluate(`delete fixture.fail['/timetable']`);
  });
  await check('site search preserves opening the actual native destination',async()=>{
    await tab('workbench'); await input('#siteSearch','图书馆'); assert.equal(await evaluate(`document.querySelectorAll('.linkrow:not([hidden])').length`),1);
    await click('.linkrow:not([hidden])'); assert.equal(await evaluate(`fixture.calls.filter(c=>c.route==='/openSite').at(-1).args.url`),'https://example.test/library');
    await input('#siteSearch','没有这个服务'); assert.ok(await has('没有匹配')); await input('#siteSearch','');
  });
  await check('amount privacy survives asynchronous refresh and page navigation',async()=>{
    await tab('services'); await click('#maskAmounts'); await wait(`document.querySelector('#qzRefresh')!==null`);
    assert.ok(!await has('86.50')); assert.ok(!await has('42.60')); assert.ok(!await has('2.40'));
    await click('#qzRefresh'); assert.ok(!await has('86.50')); await tab('me'); await tab('services'); assert.ok(!await has('86.50'));
    await click('#maskAmounts'); assert.ok(await has('86.50'));
  });
  await check('late cache cannot replace fresh service data',async()=>{
    await evaluate(`fixture.hold['/qzCache']=true;fixture.hold['/yxyCache']=true`); await tab('services'); assert.ok(await has('86.50'));
    await evaluate(`fixture.pending.splice(0).forEach(p=>p.deliver());fixture.hold={}`); await pause(60); assert.ok(await has('86.50')); assert.ok(!await has('19.99'));
  });
  await check('homework refresh is idempotent and sorted deletion removes the intended item',async()=>{
    await tab('study'); await click('#cxRefresh'); await click('#cxRefresh'); assert.equal(await evaluate(`document.querySelectorAll('#cxSec').length`),1);
    await click('#mwAdd'); await input('#mwTitle','晚截止'); await input('#mwDue','2026-09-12 12:00'); await click('#mwSave');
    await click('#mwAdd'); await input('#mwTitle','早截止'); await input('#mwDue','2026-09-08 12:00'); await click('#mwSave');
    assert.equal(await evaluate(`document.querySelector('#mwList .t1').textContent`),'早截止'); await click('#mwList [data-i]');
    assert.equal(await evaluate(`document.querySelector('#mwList .t1').textContent`),'晚截止');
  });
  await check('grades and exams use live bridge results, not sample values',async()=>{
    await click('[data-s="grades"]'); assert.ok(await has('3.56')); await layout('grades'); await screenshot('grades');
    await click('.secbody .row'); assert.ok(await evaluate(`document.querySelector('[role="dialog"]').textContent.includes('88')`)); await evaluate('window.__back()');
    await click('[data-s="exams"]'); assert.ok(await has('高等数学')); await layout('exams');
    await click('.secbody .row'); assert.ok(await evaluate(`document.querySelector('[role="dialog"]').textContent.includes('A203')`)); await evaluate('window.__back()');
  });
  await check('month requests cannot repaint a later month or another page',async()=>{
    await tab('services'); await click('#qzInline'); await evaluate(`fixture.hold['/qzBills']=true`); await click('#qzRef'); await click('#qzPrev');
    await evaluate(`fixture.pending.at(-1).deliver();fixture.pending[0].deliver();fixture.pending=[];fixture.hold={}`); await pause(80);
    assert.ok(await evaluate(`document.querySelector('#qzMonth').textContent.includes('8 月')`)); assert.ok(await has('这个月没有'));
    await evaluate(`fixture.hold['/qzBills']=true`); await click('#qzRef'); await evaluate('window.__back()');
    await evaluate(`fixture.pending.splice(0).forEach(p=>p.deliver());fixture.hold={}`); await pause(100); assert.ok(await has('生活服务'));
  });
  await check('theme persists through native preference and settings controls reach native',async()=>{
    await tab('me'); await click('#appearance'); await click('#themeOptions button:nth-child(3)'); assert.equal(await evaluate(`document.documentElement.dataset.theme`),'dark'); await layout('dark'); await screenshot('dark');
    await evaluate('window.__back()'); await click('#goMsgSettings'); await click('#remOpts [data-v="15"]'); assert.equal(await evaluate(`fixture.data['/msgSettings'].reminderLeadMin`),15);
    await click('[data-action="permission"]'); assert.ok(await evaluate(`fixture.calls.some(c=>c.route==='/notificationSettings')`));
    await evaluate('window.__back()'); await click('#goPinWidget'); await click('#pinCard'); assert.ok(await evaluate(`fixture.calls.some(c=>c.route==='/pinWidget')`));
  });
  await check('large text still scrolls and form controls remain inside the viewport',async()=>{
    await evaluate(`document.documentElement.style.fontSize='24px'`);
    for(const name of ['schedule','study','workbench','services','me']) { await tab(name); await layout('large-'+name); }
    await click('#goTermSet'); await layout('large-form'); await screenshot('large-text');
    await evaluate(`document.documentElement.style.fontSize='16px'`);
  });
  await check('unbound accounts retain independent life-service entry points',async()=>{
    await evaluate(`for(const p of ['/qzStatus','/yxyStatus','/ujingStatus','/cxStatus'])fixture.data[p].bound=false`);
    await tab('services'); await click('#serviceAccounts'); await click('#btnUnbind'); assert.ok(await has('尚未绑定'));
    await layout('unbound-accounts');
  });
  await check('unbound login validates locally and reports a real bridge error without success',async()=>{
    await tab('me'); await layout('login'); await screenshot('login');
    const before=await evaluate(`fixture.calls.filter(c=>c.route==='/bind').length`);
    await click('#btnBind'); assert.equal(await evaluate(`fixture.calls.filter(c=>c.route==='/bind').length`),before);
    await input('#inXh','TEST-ONLY'); await input('#inPwd','synthetic-test-value'); await evaluate(`fixture.fail['/bind']='auth'`); await click('#btnBind');
    assert.equal(await evaluate(`document.querySelector('#btnBind').disabled`),false); assert.ok(await evaluate(`document.querySelector('#toast').textContent.includes('失败')`));
    await evaluate(`delete fixture.fail['/bind']`);
  });
  await check('both Ujing SMS entry points explain delayed delivery and retain failure feedback',async()=>{
    await tab('services'); await click('#serviceAccounts'); await input('#aujPhone','13800000000'); await click('#aujSend');
    assert.ok(await evaluate(`document.querySelector('#toast').textContent.includes('已请求发送') && document.querySelector('#toast').textContent.includes('1 分钟')`));
    assert.ok(await evaluate(`document.querySelector('#aujSend').disabled`));
    await evaluate('window.__back()'); await click('#ujBind'); await input('#ujPhone','13800000000'); await click('#ujSms');
    assert.ok(await evaluate(`document.querySelector('#toast').textContent.includes('1 分钟')`));
    const sent=await evaluate(`fixture.calls.filter(c=>c.route==='/ujingSendSms').length`);
    await click('#ujSms'); assert.equal(await evaluate(`fixture.calls.filter(c=>c.route==='/ujingSendSms').length`),sent);
    await evaluate(`window.__back();fixture.fail['/ujingSendSms']='network'`); await click('#ujBind'); await input('#ujPhone','13800000000'); await click('#ujSms');
    assert.ok(await evaluate(`document.querySelector('#toast').textContent.includes('失败')`));
    assert.equal(await evaluate(`document.querySelector('#ujSms').textContent`),'获取验证码');
    await evaluate(`delete fixture.fail['/ujingSendSms'];window.__back()`);
  });
  await check('empty timetable stays empty, with no demo course or invented amount',async()=>{
    assert.deepEqual(await evaluate('fixture.unexpected'),[]); assert.deepEqual(await evaluate('fixture.network'),[]);
    const setup=await send('Page.addScriptToEvaluateOnNewDocument',{source:`fixture.data['/timetable']={slots:[],practice:[]};`});
    await send('Page.reload'); await wait(`!!document.querySelector('#courseHero')`);
    assert.equal(await evaluate(`document.querySelectorAll('.blk').length`),0); assert.ok(await has('今天没有课程')); await layout('empty-timetable');
    await send('Page.removeScriptToEvaluateOnNewDocument',{identifier:setup.identifier});
  });
  await check('startup status failure is distinct from unbound and can retry',async()=>{
    assert.deepEqual(await evaluate('fixture.unexpected'),[]); assert.deepEqual(await evaluate('fixture.network'),[]);
    const setup=await send('Page.addScriptToEvaluateOnNewDocument',{source:`fixture.fail['/status']='network';`});
    await send('Page.reload'); await wait(`document.querySelector('#page')?.textContent.includes('账号状态读取失败')`);
    assert.ok(!await has('绑定教务账号')); await layout('startup-error');
    await evaluate(`delete fixture.fail['/status']`); await click('.empty button'); await wait(`!!document.querySelector('#courseHero')`);
    await send('Page.removeScriptToEvaluateOnNewDocument',{identifier:setup.identifier});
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
