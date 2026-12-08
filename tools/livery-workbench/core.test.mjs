import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {fit, composite, blendPixels, decodeModel, legacyFaceColor, safeName, History, panelAt, SIZE, visitFaceTexels, migrateLegacyPixels, paintMask, clipToCar, templatePixels} from './core.mjs';
const model = decodeModel(JSON.parse(readFileSync(new URL('../../build/livery/workbench-model.json', import.meta.url))));
test('aspect fit matches Java rounding and integer division', () => {
    for (const v of model.fitReference) assert.deepEqual(Object.values(fit(...v.slice(0,6))), v.slice(6));
    assert.throws(() => fit(0,1,0,0,2,2));
});
test('alpha blending matches every Java reference vector', () => {
    const rgba = v => [v>>>16&255,v>>>8&255,v&255,v>>>24];
    for (const [s,b,e] of model.compositeReference) {
        assert.equal(composite(s,b),e>>>0);
        const pixels=new Uint8ClampedArray(rgba(b));blendPixels(pixels,new Uint8ClampedArray(rgba(s)));
        assert.deepEqual([...pixels],rgba(e));
    }
});
test('binary buffers retain every face and white fallback UV', () => {
    assert.equal(model.positions.length,model.faceCount*12);assert.equal(model.normals.length,model.faceCount*3);
    assert.equal(model.uvs.length,model.faceCount*8);
    for(let f=0;f<model.faceCount;f++) {
        assert.ok([...model.positions.subarray(f*12,f*12+12)].every(Number.isFinite));
        if(!model.paintable[f]) assert.ok([...model.uvs.subarray(f*8,f*8+8)].every(v=>v===.5/SIZE));
        else {assert.ok(model.panels[f]>=0&&model.panels[f]<model.regions.length);assert.ok(model.samples[f*2]<SIZE&&model.samples[f*2+1]<SIZE);}
    }
});
test('legacy uses Java sample coordinates and transparent fallback on every face', () => {
    const pixels=new Uint8ClampedArray(SIZE*SIZE*4);
    for(let f=0;f<model.faceCount;f++) {
        assert.equal(legacyFaceColor(model,f,pixels,0),model.palettes[0].colors[f]);
        if(model.paintable[f]) {
            const i=(model.samples[f*2+1]*SIZE+model.samples[f*2])*4;
            pixels.set([18,52,86,255],i);assert.equal(legacyFaceColor(model,f,pixels,0),0xff123456);pixels.fill(0,i,i+4);
        }
    }
});
test('undo/redo restores layers and drops abandoned redo branches', () => {
    const h=new History(2),a={layers:[]},b={layers:[{x:5}]},c={layers:[{x:9}]};
    h.push(a);h.push(b);assert.deepEqual(h.back(c),b);assert.deepEqual(h.back(b),a);assert.deepEqual(h.forward(a),b);
    h.push(b);assert.equal(h.forward(c),null);
});
test('panel bounds and exported filenames match mod conventions', () => {
    assert.equal(panelAt([{x:8,y:9,width:10,height:10}],8,9),0);
    assert.equal(panelAt([{x:8,y:9,width:10,height:10}],18,19),-1);
    assert.equal(safeName('My Racing Livery!'),'picture_v2_my_racing_livery_');
});
test('surface mask covers nearest-filtered slivers and UV lines without filling island rectangles', () => {
    const triangle = points => ({faceCount:1,paintable:[1],uvs:points.flat().map(v=>v/SIZE),samples:[10,10]});
    let mask=paintMask(triangle([[10.1,10.1],[10.2,10.1],[10.1,10.2],[10.1,10.2]]));
    assert.equal(mask[10*SIZE+10],1);assert.equal(mask[12*SIZE+12],0);
    mask=paintMask(triangle([[10.1,10.1],[14.9,10.1],[10.1,14.9],[10.1,14.9]]));
    assert.equal(mask[11*SIZE+11],1);assert.equal(mask[14*SIZE+14],0);
    mask=paintMask(triangle([[20.1,20.1],[22.1,22.1],[21.1,21.1],[21.1,21.1]]));
    assert.equal(mask[21*SIZE+21],1);
});
test('all real face samples stay covered and painting is removed from unused texels', () => {
    const mask=paintMask(model);
    assert.ok(mask.reduce((a,b)=>a+b,0)<SIZE*SIZE);
    for(let f=0;f<model.faceCount;f++)if(model.paintable[f]) {
        for(const tri of [[0,1,2],[2,3,0]])for(let a=0;a<=8;a++)for(let b=0;b<=8-a;b++) {
            const weights=[a/8,b/8,1-(a+b)/8];let u=0,v=0;
            for(let i=0;i<3;i++){u+=weights[i]*model.uvs[f*8+tri[i]*2]*SIZE;v+=weights[i]*model.uvs[f*8+tri[i]*2+1]*SIZE;}
            assert.equal(mask[Math.floor(v)*SIZE+Math.floor(u)],1,`Face ${f} loses a sampled texel`);
        }
    }
    const pixels=new Uint8ClampedArray(SIZE*SIZE*4).fill(200);clipToCar(pixels,mask);
    const template=templatePixels(model,()=>0xffaabbcc);
    for(let i=1;i<mask.length;i++) {
        assert.equal(pixels[i*4+3],mask[i]?200:0);
        assert.equal(template[i*4+3],mask[i]?255:0);
        if(!mask[i])assert.deepEqual([...template.subarray(i*4,i*4+4)],[0,0,0,0]);
    }
    assert.deepEqual([...pixels.subarray(0,4)],[255,255,255,255]);
});
test('v2 has zero face-to-face texel aliasing, including UV edge samples', () => {
    const owner=new Int32Array(SIZE*SIZE).fill(-1);
    for(let f=0;f<model.faceCount;f++)visitFaceTexels(model,f,index=>{
        assert.ok(owner[index]===-1||owner[index]===f,`Faces ${owner[index]} and ${f} share ${index}`);owner[index]=f;
    });
    assert.equal(owner[0],-1);
});
test('legacy PNG import reprojects into the independent layout without changing solid face colors', () => {
    const old=new Uint8ClampedArray(512*512*4);for(let i=0;i<old.length;i+=4)old.set([23,91,180,255],i);
    const migrated=migrateLegacyPixels(model,old),mask=paintMask(model);
    for(let i=1;i<mask.length;i++)assert.deepEqual([...migrated.subarray(i*4,i*4+4)],mask[i]?[23,91,180,255]:[0,0,0,0]);
});
