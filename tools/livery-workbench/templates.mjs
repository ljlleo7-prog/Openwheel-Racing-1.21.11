import {deflateSync} from 'node:zlib';
import {mkdir,writeFile} from 'node:fs/promises';
import path from 'node:path';
import {SIZE,decodeModel,paintMask,templatePixels} from './core.mjs';

// Tiny dependency-free PNG writer. Templates contain actual RGBA texels, no guides
// or labels in the image that might accidentally become paint on the car.
const crcTable=Uint32Array.from({length:256},(_,n)=>{
    for(let k=0;k<8;k++)n=n&1?0xedb88320^(n>>>1):n>>>1;
    return n>>>0;
});
function chunk(type,data) {
    const name=Buffer.from(type), payload=Buffer.concat([name,data]);
    let crc=0xffffffff;for(const byte of payload)crc=crcTable[(crc^byte)&255]^(crc>>>8);
    const header=Buffer.alloc(4),tail=Buffer.alloc(4);header.writeUInt32BE(data.length);tail.writeUInt32BE((crc^0xffffffff)>>>0);
    return Buffer.concat([header,payload,tail]);
}
export function encodePng(pixels) {
    const header=Buffer.alloc(13);header.writeUInt32BE(SIZE,0);header.writeUInt32BE(SIZE,4);header[8]=8;header[9]=6;
    const rows=Buffer.alloc((SIZE*4+1)*SIZE);
    for(let y=0;y<SIZE;y++)rows.set(pixels.subarray(y*SIZE*4,(y+1)*SIZE*4),y*(SIZE*4+1)+1);
    return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',header),chunk('IDAT',deflateSync(rows)),chunk('IEND',Buffer.alloc(0))]);
}
export async function exportTemplates(raw,directory) {
    const model=decodeModel(raw),mask=paintMask(model);
    const colors={'Chassis':0xffd6dce3,'Wheel_Front_Left':0xff65b5ee,'Wheel_Front_Right':0xff52cbb7,
        'Wheel_Rear_Left':0xfff3ab63,'Wheel_Rear_Right':0xffb696e9,'Left-FW-Endplate':0xffefce67,'Right-FW-Endplate':0xffed91ae};
    const transparent=templatePixels(model,f=>colors[(model.regions[model.panels[f]].group || model.regions[model.panels[f]].name)]??0xffd6dce3);
    const black=transparent.slice(),stencil=new Uint8ClampedArray(transparent.length);
    for(let i=0;i<mask.length;i++) {
        if(!mask[i])black.set([0,0,0,255],i*4);
        stencil.set(mask[i]?[255,255,255,255]:[0,0,0,255],i*4);
    }
    await mkdir(directory,{recursive:true});
    for(const[name,pixels]of[['picture_v2_template_transparent.png',transparent],['picture_v2_template_black.png',black],['paint-mask.png',stencil]]) {
        await writeFile(path.join(directory,name),encodePng(pixels));
    }
    const covered=mask.reduce((a,b)=>a+b,0);
    const manifest={size:SIZE,modelSha256:raw.modelSha256,paintableTexels:covered-1,reservedWhiteTexel:[0,0],unusedTexels:SIZE*SIZE-covered,
        palette:Object.fromEntries(Object.entries(colors).map(([group,c])=>[group,'#'+(c&0xffffff).toString(16).padStart(6,'0')]))};
    await writeFile(path.join(directory,'template-info.json'),JSON.stringify(manifest,null,2)+'\n');
    console.log(`Exported surface templates: ${covered-1} paintable texels; ${manifest.unusedTexels} unused texels left clear.`);
}
