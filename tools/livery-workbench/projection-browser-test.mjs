import{chromium}from'playwright';
import assert from'node:assert/strict';
import{fileURLToPath}from'node:url';
import path from'node:path';
import{writeFile,mkdir}from'node:fs/promises';
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..');
const browser=await chromium.launch({channel:'chrome',headless:true,args:['--use-angle=swiftshader','--enable-unsafe-swiftshader']});
const page=await browser.newPage({viewport:{width:1600,height:1100},acceptDownloads:true});
page.setDefaultTimeout(30000);const errors=[];
page.on('pageerror',e=>errors.push(e.message));page.on('console',m=>{if(m.type()==='error')errors.push(m.text());});
const field=async(id,v)=>{await page.fill('#'+id,''+v);await page.locator('#'+id).dispatchEvent('change');};
const hash=()=>page.evaluate(()=>{let h=2166136261;for(const b of window.liveryWorkbench.editorPixels)h=Math.imul(h^b,16777619);return h>>>0;});
try{
 await page.goto(new URL('../../build/livery/livery-workbench.html',import.meta.url).href);
 await page.waitForFunction(()=>window.liveryWorkbench?.ready);
 const baseHash=await hash();
 const originalIndices=await page.evaluate(()=>Array.from(window.liveryWorkbench.geometry.getIndex().array));
 const fixture=await page.evaluate(()=>{const c=document.createElement('canvas');c.width=256;c.height=128;const x=c.getContext('2d');
  x.fillStyle='#ffffff';x.fillRect(0,0,256,128);
  x.fillStyle='#172957';x.fillRect(0,0,128,64);x.fillStyle='#20cfa0';x.fillRect(128,0,128,64);
  x.fillStyle='#ffab29';x.fillRect(0,64,128,64);x.fillStyle='#c9368f';x.fillRect(128,64,128,64);
  x.fillStyle='#192b59';x.fillRect(8,4,2,2);
  x.clearRect(110,32,36,48);x.fillStyle='#ffffff';x.font='bold 52px sans-serif';x.textAlign='center';x.fillText('27',128,84);return c.toDataURL('image/png');});
 await page.setInputFiles('#car-image-file',{name:'topology-check.png',mimeType:'image/png',buffer:Buffer.from(fixture.split(',')[1],'base64')});
 await page.click('#picture-import button[value=import]');
 await page.waitForFunction(()=>window.liveryWorkbench.projection?.count>0);
 assert.deepEqual(errors,[]);
 assert.deepEqual(await page.evaluate(()=>Array.from(window.liveryWorkbench.geometry.getIndex().array)),originalIndices,'Building the visibility BVH preserves renderer face and picking order');
 const initial=await page.evaluate(()=>window.liveryWorkbench.projection);
 assert.equal(await page.evaluate(()=>window.liveryWorkbench.state.layers.length),0,'Placement preview is reversible');
 // Drag moves the projected image; resize keeps its aspect ratio by default.
 const box=await page.locator('#projection-box').boundingBox();
 await page.mouse.move(box.x+box.width/2,box.y+box.height/2);await page.mouse.down();await page.mouse.move(box.x+box.width/2+20,box.y+box.height/2+10,{steps:4});await page.mouse.up();
 assert.ok(Math.abs((await page.evaluate(()=>window.liveryWorkbench.projection.x))-initial.x-20)<1);
 const handle=await page.locator('#projection-resize').boundingBox();
 await page.mouse.move(handle.x+handle.width/2,handle.y+handle.height/2);await page.mouse.down();await page.mouse.move(handle.x+handle.width/2+24,handle.y+handle.height/2+12,{steps:4});await page.mouse.up();
 const resized=await page.evaluate(()=>window.liveryWorkbench.projection);assert.ok(Math.abs(resized.w/resized.h-2)<.01);
 await page.click('#projection-rotate-right');assert.equal(await page.evaluate(()=>window.liveryWorkbench.projection.angle),15);
 await page.click('#flip-x');assert.equal(await page.evaluate(()=>window.liveryWorkbench.projection.flipX),true);
 await field('layer-angle',0);await page.click('#flip-x');
 const orbitBefore=await page.evaluate(()=>window.liveryWorkbench.camera.position.toArray());
 const orbitBox=await page.locator('#projection-box').boundingBox();
 await page.mouse.move(orbitBox.x+orbitBox.width/2,orbitBox.y+orbitBox.height/2);await page.mouse.down({button:'right'});
 await page.mouse.move(orbitBox.x+orbitBox.width/2+20,orbitBox.y+orbitBox.height/2,{steps:3});await page.mouse.up({button:'right'});
 const orbitAfter=await page.evaluate(()=>window.liveryWorkbench.camera.position.toArray());
 assert.ok(orbitAfter.some((v,i)=>Math.abs(v-orbitBefore[i])>.01),'Right-drag orbits even inside the picture placement box');
 await page.waitForFunction(()=>window.liveryWorkbench.projection?.count>0);
 await page.click('#apply-projection');
 const projected=await page.evaluate(()=>window.liveryWorkbench.state.layers.at(-1));
 assert.equal(projected.type,'projection');assert.ok(projected.baked.startsWith('data:image/png'));
 const appliedHash=await hash();assert.notEqual(appliedHash,baseHash);
 const topology=await page.evaluate(async()=>{
  const a=window.liveryWorkbench,m=a.model,item=a.state.layers.at(-1),image=new Image();image.src=item.baked;await image.decode();
  const c=document.createElement('canvas');c.width=c.height=m.size;const ctx=c.getContext('2d');ctx.drawImage(image,0,0);const data=ctx.getImageData(0,0,m.size,m.size).data;
  const faces=new Set(),colors=new Set(),rayFaces=new Set();let visibleBackFaceTexels=0,occludedSamples=0,raySamples=0,backFaceRaySamples=0;
  for(let f=0;f<m.faceCount;f++)if(m.paintable[f]){
   const r=m.regions[m.panels[f]];for(let y=r.y;y<r.y+r.height;y++)for(let x=r.x;x<r.x+r.width;x++){
    const i=(y*m.size+x)*4;if(!data[i+3])continue;faces.add(f);colors.add(data.slice(i,i+3).join(','));
    const cx=(m.positions[f*12]+m.positions[f*12+3]+m.positions[f*12+6])/3,cz=(m.positions[f*12+2]+m.positions[f*12+5]+m.positions[f*12+8])/3;
    const center=[0,1,2].map(ch=>(m.positions[f*12+ch]+m.positions[f*12+3+ch]+m.positions[f*12+6+ch])/3);
    const facing=center.reduce((sum,v,ch)=>sum+m.normals[f*3+ch]*(a.camera.position.getComponent(ch)-v),0);
    if(facing<-.0001)visibleBackFaceTexels++;
    const wantRay=(facing<-.0001&&backFaceRaySamples<32)||(f%37===0&&raySamples-backFaceRaySamples<32);
    if(wantRay&&!rayFaces.has(f)){
     const loX=m.uvs[f*8]*m.size,loY=m.uvs[f*8+1]*m.size;
     let u=Math.max(0,Math.min(1,(x+.5-loX)/((m.uvs[f*8+4]-m.uvs[f*8])*m.size)));
     let v=Math.max(0,Math.min(1,(y+.5-loY)/((m.uvs[f*8+5]-m.uvs[f*8+1])*m.size)));
     if(m.uvs[f*8+6]===m.uvs[f*8+4]&&v>u)u=v=(u+v)/2;
     const vertices=v<=u?[0,1,2]:[0,2,3],weights=v<=u?[1-u,u-v,v]:[1-v,u,v-u];
     const world=[0,1,2].map(ch=>vertices.reduce((sum,p,j)=>sum+weights[j]*m.positions[f*12+p*3+ch],0));
     const ray=a.inspectProjectionRay(world);if(ray.closest<ray.distance-.015)occludedSamples++;raySamples++;rayFaces.add(f);if(facing<-.0001)backFaceRaySamples++;
    }
   }
  }
  return {faces:faces.size,colors:colors.size,visibleBackFaceTexels,occludedSamples,raySamples,backFaceRaySamples};
 });
 assert.ok(topology.faces>10,'A single picture crosses many independently oriented face patches');
 assert.ok(topology.colors>=4,'Projected picture preserves its distinct colors');
 assert.ok(topology.raySamples>5&&topology.backFaceRaySamples>5,'Visibility follows the mod two-sided renderer, including visible back-facing geometry');assert.equal(topology.occludedSamples,0,'Independent geometry rays find no paint through the body');
 console.log('Projection geometry checked',topology);
 await page.locator('[data-view="right"]').click();assert.equal(await hash(),appliedHash,'Applied projection stays attached while orbiting');
 await page.click('#undo');assert.equal(await hash(),baseHash);await page.click('#redo');assert.equal(await hash(),appliedHash);
 // Editing an existing projection restores its projector view; Cancel preserves it.
 await page.locator('#layer-list .layer-row').first().click();await page.click('#edit-placement');await page.waitForFunction(()=>window.liveryWorkbench.projection?.count>0);
 await field('layer-x',20);await page.click('#cancel-projection');assert.equal(await hash(),appliedHash);
 const downloadProject=page.waitForEvent('download');await page.click('#save-project');const project=await downloadProject;
 const savedPath=path.join(root,'build/livery/projected-picture.json');await project.saveAs(savedPath);
 await page.setInputFiles('#project-file',savedPath);await page.waitForFunction(()=>document.querySelector('#status').textContent.includes('Project opened'));
 assert.equal(await hash(),appliedHash,'Projection survives project save/reload');
 const fresh=await browser.newPage({viewport:{width:1200,height:900}});
 await fresh.goto(new URL('../../build/livery/livery-workbench.html',import.meta.url).href);await fresh.waitForFunction(()=>window.liveryWorkbench?.ready);
 await fresh.setInputFiles('#project-file',savedPath);await fresh.waitForFunction(()=>document.querySelector('#status').textContent.includes('Project opened'));
 const freshHash=await fresh.evaluate(()=>{let h=2166136261;for(const b of window.liveryWorkbench.editorPixels)h=Math.imul(h^b,16777619);return h>>>0;});
 assert.equal(freshHash,appliedHash,'Baked projection survives a fresh browser session without cached images');await fresh.close();
 // Clipboard paste and dropping over the active placement box both target the model.
 await page.locator('#viewport>canvas').focus();
 await page.evaluate(async src=>{const bytes=Uint8Array.from(atob(src.split(',')[1]),c=>c.charCodeAt(0)),dt=new DataTransfer();dt.items.add(new File([bytes],'clipboard-logo.png',{type:'image/png'}));document.querySelector('#viewport>canvas').dispatchEvent(new ClipboardEvent('paste',{bubbles:true,cancelable:true,clipboardData:dt}));},fixture);
 await page.click('#picture-import button[value=import]');
 await page.waitForFunction(()=>window.liveryWorkbench.projection?.name==='clipboard-logo.png'&&window.liveryWorkbench.projection.count>0);
 await page.evaluate(src=>{const bytes=Uint8Array.from(atob(src.split(',')[1]),c=>c.charCodeAt(0)),dt=new DataTransfer();dt.items.add(new File([bytes],'dropped-logo.png',{type:'image/png'}));document.querySelector('#projection-box').dispatchEvent(new DragEvent('drop',{bubbles:true,cancelable:true,dataTransfer:dt}));},fixture);
 await page.click('#picture-import button[value=import]');
 await page.waitForFunction(()=>window.liveryWorkbench.projection?.name==='dropped-logo.png'&&window.liveryWorkbench.projection.count>0);
 await page.click('#cancel-projection');assert.equal(await hash(),appliedHash);
 // Adding a picture while a projection is selected leaves the previous layer intact.
 await page.locator('#layer-list .layer-row').first().click();
 const chooser = page.waitForEvent('filechooser');
 await page.click('#place-picture');
 await (await chooser).setFiles({name:'second-picture.png',mimeType:'image/png',buffer:Buffer.from(fixture.split(',')[1],'base64')});
 const importDialog = page.locator('#picture-import');
 const preview = importDialog.locator('canvas');
 await preview.waitFor();
 const cropBox = await preview.boundingBox();
 await page.mouse.move(cropBox.x+8,cropBox.y+4);await page.mouse.down();
 await page.mouse.move(cropBox.x+247,cropBox.y+123);await page.mouse.up();
 assert.equal(await importDialog.locator('[name=w]').inputValue(),'240');
 await page.click('#pick-import-color');
 await preview.click({position:{x:24,y:24}});
 assert.equal(await importDialog.locator('[name=keyColor]').inputValue(),'#172957');
 await importDialog.locator('[name=tolerance]').fill('5');
 await importDialog.locator('button[value=import]').click();
 await page.waitForFunction(()=>window.liveryWorkbench.projection?.count>0);
 await page.click('#apply-projection');
 const stacked = await page.evaluate(()=>window.liveryWorkbench.state.layers);
 assert.equal(stacked.length,2);
 assert.deepEqual(stacked[0],projected);
 assert.equal(stacked[1].name,'second-picture.png');
 assert.equal(stacked[1].sourceW,240);assert.equal(stacked[1].sourceH,120);
 const keyed = await page.evaluate(async src=>{
  const image=new Image();image.src=src;await image.decode();
  const canvas=document.createElement('canvas');canvas.width=image.width;canvas.height=image.height;
  const ctx=canvas.getContext('2d');ctx.drawImage(image,0,0);
  return [ctx.getImageData(0,0,1,1).data[3],...ctx.getImageData(150,5,1,1).data,ctx.getImageData(115,40,1,1).data[3]];
 },stacked[1].src);
 assert.deepEqual(keyed,[0,32,207,160,255,0],'Crop keeps color and existing transparency while removing the selected color');

 await page.click('#undo');assert.equal(await hash(),appliedHash);
 const gpu=await page.evaluate(()=>window.liveryWorkbench.verifyGpu());assert.equal(gpu.mismatches,0);
 await page.setViewportSize({width:390,height:844});await page.locator('#layer-list .layer-row').first().click();await page.click('#edit-placement');await page.waitForFunction(()=>window.liveryWorkbench.projection?.count>0);
 assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
 await mkdir(path.join(root,'build/livery/screenshots'),{recursive:true});
 await page.screenshot({path:path.join(root,'build/livery/screenshots/picture-projection-mobile.png'),fullPage:true});
 await page.click('#cancel-projection');await page.setViewportSize({width:1600,height:1100});await page.locator('[data-view="iso"]').click();await page.waitForTimeout(250);await page.evaluate(()=>window.liveryWorkbench.render());
 await page.screenshot({path:path.join(root,'build/livery/screenshots/picture-projection.png'),fullPage:true});
 assert.deepEqual(errors,[]);
 const result={passed:true,...topology,gpu,undoRedo:true,saveReload:true,anchoredAfterOrbit:true};
 await writeFile(path.join(root,'build/livery/picture-projection-verification.json'),JSON.stringify(result,null,2)+'\n');console.log(JSON.stringify(result,null,2));
}catch(error){
 console.error('Projection diagnostics',errors,await page.locator('#status').textContent(),await page.evaluate(()=>{const p=window.liveryWorkbench?.projection;return p?{x:p.x,y:p.y,w:p.w,h:p.h,count:p.count}:null;}));
 throw error;
}finally{await browser.close();}
