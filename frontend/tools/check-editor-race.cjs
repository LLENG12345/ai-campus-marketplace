// Browser regression against a LOCAL acceptance server. No database updates or cleanup.
// Requires playwright as a local test tool, or PLAYWRIGHT_MODULE_PATH pointing to its module.
const {chromium}=require(process.env.PLAYWRIGHT_MODULE_PATH||'playwright');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const base=process.env.P0_BASE_URL,accountsFile=process.env.P0_ACCOUNTS_FILE,output=process.env.P0_EVIDENCE_DIR;
assert.ok(/^http:\/\/127\.0\.0\.1:\d+$/.test(base||'')&&accountsFile&&output,'Explicit local acceptance URL, private account file and evidence directory required');
const accounts=JSON.parse(fs.readFileSync(accountsFile));fs.mkdirSync(output,{recursive:true});
async function api(ctx,method,url,data,multipart){const headers={};if(method!=='GET'){const t=(await(await ctx.request.get(base+'/api/auth/csrf')).json()).data;headers[t.headerName]=t.token;}const r=await ctx.request.fetch(base+'/api'+url,{method,headers,data,multipart});assert.equal(r.status(),200,method+' '+url);return (await r.json()).data;}
(async()=>{const browser=await chromium.launch({channel:process.env.P0_BROWSER_CHANNEL||'msedge',headless:true});try{
 const context=await browser.newContext();await api(context,'POST','/auth/login',{username:accounts.admin,password:accounts.password});const category=(await api(context,'GET','/categories'))[0];
 const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jCxkAAAAASUVORK5CYII=','base64');
 const products=[];for(const label of ['old','new']){const file=await api(context,'POST','/files',undefined,{file:{name:'race.png',mimeType:'image/png',buffer:png}});const p=await api(context,'POST','/products',{title:'路由并发回归 '+label+' '+Date.now(),description:'真实HTTP延迟返回保护',price:12,categoryId:category.id,condition:'GOOD',location:'公共交接点',imageIds:[]});products.push(p);}
 const page=await context.newPage();let release;const held=new Promise(r=>release=r);let captured;const capturedPromise=new Promise(r=>captured=r);let delivered;const deliveredPromise=new Promise(r=>delivered=r);
 await page.route('**/api/products/'+products[0].id,async route=>{const response=await route.fetch();captured();await held;await route.fulfill({response});delivered();});
 await page.goto(base+'/products/'+products[0].id+'/edit');await capturedPromise;
 await page.evaluate(id=>document.querySelector('#app').__vue_app__.config.globalProperties.$router.push('/products/'+id+'/edit'),products[1].id);
 await page.waitForFunction(title=>document.querySelector('input[maxlength="100"]')?.value===title,products[1].title);const completed=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/products/'+products[0].id);release();await deliveredPromise;
 // Drain the actual response and Vue's queued DOM update, without using a timing-only sleep.
 await completed;
 await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
 const displayed=await page.getByLabel('商品标题',{exact:true}).inputValue();const report={productIds:products.map(p=>p.id),url:page.url(),displayedTitle:displayed,expectedTitle:products[1].title,staleResponseOverwrote:displayed!==products[1].title};
 await page.screenshot({path:path.join(output,'editor-race.png'),fullPage:true,animations:'disabled'});fs.writeFileSync(path.join(output,'editor-race.json'),JSON.stringify(report,null,2));
 assert.equal(displayed,products[1].title,'An older editor response must never replace the current form');console.log('Product editor race regression passed');
}finally{await browser.close()}})().catch(e=>{console.error(e.message);process.exitCode=1});
