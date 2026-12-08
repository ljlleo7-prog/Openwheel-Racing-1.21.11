import {chromium} from 'playwright';
import assert from 'node:assert/strict';
import {mkdir} from 'node:fs/promises';
const browser=await chromium.launch({channel:'chrome',headless:true,args:['--use-angle=swiftshader','--enable-unsafe-swiftshader']});
const page=await browser.newPage({viewport:{width:1600,height:1000},locale:'en-US'}), errors=[];
page.on('pageerror',e=>errors.push(e.message));
try{
 await page.goto(new URL('../../build/livery/livery-workbench.html',import.meta.url).href);
 await page.waitForFunction(()=>window.liveryWorkbench?.ready);
 const state=await page.evaluate(()=>window.liveryWorkbench.state);
 await page.selectOption('#language','zh-CN');
 assert.equal(await page.locator('html').getAttribute('lang'),'zh-CN');
 assert.equal(await page.locator('#place-picture').textContent(),'在车身贴图');
 assert.equal(await page.locator('#export').textContent(),'导出 PNG');
 await page.click('#help');assert.match(await page.locator('#help-dialog').textContent(),/空格/);await page.locator('#help-dialog button').click();
 await page.selectOption('#palette','1');assert.equal(await page.locator('#status').textContent(),'已更新配色。');
 await page.selectOption('#language','en');assert.equal(await page.locator('#status').textContent(),'Palette updated.');
 await page.selectOption('#language','zh-CN');assert.equal(await page.locator('#status').textContent(),'已更新配色。');
 await page.reload();await page.waitForFunction(()=>window.liveryWorkbench?.ready);
 assert.equal(await page.locator('#language').inputValue(),'zh-CN');
 await page.selectOption('#language','en');
 await page.fill('#zoom','137.25');await page.locator('#zoom').dispatchEvent('change');
 assert.ok(Math.abs(await page.locator('#canvas-wrap').evaluate(e=>e.getBoundingClientRect().width)-1024*1.3725)<.1);
 // Zoom keeps the atlas texel under the pointer in place.
 const area=await page.locator('#canvas-scroll').boundingBox(),x=area.x+area.width*.65,y=area.y+area.height*.65;
 const at=()=>page.locator('#canvas-wrap').evaluate((e,{x,y})=>{const r=e.getBoundingClientRect();return [(x-r.left)/r.width,(y-r.top)/r.height];},{x,y});
 const before=await at();await page.mouse.move(x,y);await page.mouse.wheel(0,-92);await page.waitForTimeout(100);
 const after=await at();assert.ok(after.every((v,i)=>Math.abs(v-before[i])<.002));
 const zoom=+(await page.locator('#zoom').inputValue());assert.ok(zoom>137.25&&zoom<200);
 // Panning never paints, even with the brush selected.
 await page.click('[data-tool="brush"]');await page.locator('#overlay').focus();
 const original=await page.evaluate(()=>window.liveryWorkbench.state.layers.length);
 const scrollBefore=await page.locator('#canvas-scroll').evaluate(e=>[e.scrollLeft,e.scrollTop]);
 await page.mouse.move(x,y);await page.keyboard.down('Space');await page.mouse.down();await page.mouse.move(x-60,y-40,{steps:4});await page.mouse.up();await page.keyboard.up('Space');
 const scrollAfter=await page.locator('#canvas-scroll').evaluate(e=>[e.scrollLeft,e.scrollTop]);
 assert.ok(scrollAfter[0]>scrollBefore[0]+50&&scrollAfter[1]>scrollBefore[1]+30);
 assert.equal(await page.evaluate(()=>window.liveryWorkbench.state.layers.length),original);
 await page.mouse.move(x,y);await page.mouse.down({button:'middle'});await page.mouse.move(x+35,y+20,{steps:3});await page.mouse.up({button:'middle'});
 assert.ok((await page.locator('#canvas-scroll').evaluate(e=>e.scrollLeft))<scrollAfter[0]-30);
 assert.equal(await page.evaluate(()=>window.liveryWorkbench.state.layers.length),original);
 await page.click('#zoom-fit');assert.ok(+(await page.locator('#zoom').inputValue())<100);
 assert.deepEqual(await page.evaluate(()=>window.liveryWorkbench.state),state);
 await mkdir(new URL('../../build/livery/screenshots/',import.meta.url),{recursive:true});
 await page.selectOption('#language','zh-CN');await page.screenshot({path:new URL('../../build/livery/screenshots/bilingual-desktop.png',import.meta.url).pathname,fullPage:true});
 await page.setViewportSize({width:390,height:844});await page.waitForTimeout(150);
 assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
 await page.screenshot({path:new URL('../../build/livery/screenshots/bilingual-mobile.png',import.meta.url).pathname,fullPage:true});
 assert.deepEqual(errors,[]);console.log('Bilingual UI, persisted language, arbitrary zoom, pointer anchor, pan without painting, and mobile layout passed.');
}finally{await browser.close();}
