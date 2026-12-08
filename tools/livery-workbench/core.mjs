export const SIZE = 1024;
export const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
export function fit(sw, sh, x, y, width, height) {
    if ([sw, sh, width, height].some(v => v <= 0)) throw new Error('Dimensions must be positive');
    const scale = Math.min(width / sw, height / sh);
    const w = Math.max(1, Math.round(sw * scale)), h = Math.max(1, Math.round(sh * scale));
    return {x: x + Math.trunc((width - w) / 2), y: y + Math.trunc((height - h) / 2), width: w, height: h};
}
export function composite(source, background) {
    const a = source >>> 24, inverse = 255 - a;
    const channel = shift => Math.floor((((source >>> shift) & 255) * a + ((background >>> shift) & 255) * inverse + 127) / 255);
    return (0xff000000 | channel(16) << 16 | channel(8) << 8 | channel(0)) >>> 0;
}
export function blendPixels(target, source, opacity = 1) {
    for (let i = 0; i < target.length; i += 4) {
        const alpha = Math.round(source[i + 3] * opacity), inverse = 255 - alpha;
        if (!alpha) continue;
        for (let c = 0; c < 3; c++) target[i + c] = Math.floor((source[i + c] * alpha + target[i + c] * inverse + 127) / 255);
        target[i + 3] = 255;
    }
}
export function decode(encoded, Type) {
    const raw = Uint8Array.from(atob(encoded), c => c.charCodeAt(0));
    return new Type(raw.buffer);
}
export function decodeModel(data) {
    return {...data, positions: decode(data.positions, Float32Array), normals: decode(data.normals, Float32Array),
        vertexNormals: data.vertexNormals ? decode(data.vertexNormals, Float32Array) : null,
        uvs: decode(data.uvs, Float32Array), samples: decode(data.samples, Uint16Array),
        panels: decode(data.panels, Int16Array), paintable: decode(data.paintable, Uint8Array),
        legacyUvs: data.legacyUvs ? decode(data.legacyUvs, Float32Array) : null,
        palettes: data.palettes.map(p => ({...p, colors: decode(p.colors, Uint32Array)}))};
}
export function panelAt(regions, x, y) {
    return regions.findIndex(p => x >= p.x && y >= p.y && x < p.x + p.width && y < p.y + p.height);
}
export function legacyFaceColor(model, face, pixels, palette) {
    const fallback = model.palettes[palette].colors[face];
    if (!model.paintable[face]) return fallback;
    const offset = (model.samples[face * 2 + 1] * SIZE + model.samples[face * 2]) * 4;
    return pixels[offset + 3] ? ((pixels[offset + 3] << 24) | pixels[offset] << 16 | pixels[offset + 1] << 8 | pixels[offset + 2]) >>> 0 : fallback;
}
export function safeName(value) {
    const clean = value.toLowerCase().replace(/[^a-z0-9_-]/g, '_').replace(/^picture_v[12]_/, '').slice(0, 60);
    return 'picture_v2_' + (clean || 'my_livery');
}

// UVs already include the Java renderer's half-texel offset. A nearest-filtered
// texture can use a texel even when only a sliver of a triangle crosses its cell.
// Test cell/triangle intersection instead of just filling triangle pixel centers.
export function visitFaceTexels(model, face, visit) {
    if (!model.paintable[face]) return;
    const points = Array.from({length: 4}, (_, v) => [model.uvs[face*8+v*2]*SIZE, model.uvs[face*8+v*2+1]*SIZE]);
    for (const ids of [[0,1,2],[2,3,0]]) {
        const p = ids.map(i => points[i]);
        const axes = p.map((a,i) => {
            const b=p[(i+1)%3], nx=a[1]-b[1], ny=b[0]-a[0];
            const projected=p.map(v=>nx*v[0]+ny*v[1]);
            return [nx,ny,Math.min(...projected),Math.max(...projected)];
        });
        const minX=clamp(Math.floor(Math.min(...p.map(v=>v[0]))),0,SIZE-1);
        const maxX=clamp(Math.floor(Math.max(...p.map(v=>v[0]))),0,SIZE-1);
        const minY=clamp(Math.floor(Math.min(...p.map(v=>v[1]))),0,SIZE-1);
        const maxY=clamp(Math.floor(Math.max(...p.map(v=>v[1]))),0,SIZE-1);
        for(let y=minY;y<=maxY;y++) for(let x=minX;x<=maxX;x++) {
            const intersects=axes.every(([nx,ny,lo,hi])=>{
                if(nx===0&&ny===0)return true;
                const center=nx*(x+.5)+ny*(y+.5), radius=(Math.abs(nx)+Math.abs(ny))*.5;
                // Include boundary contact: a UV exactly on a texel corner is
                // assigned to that texel by floor(), including shared UV edges.
                return center+radius>=lo-1e-9 && center-radius<=hi+1e-9;
            });
            if(intersects)visit(y*SIZE+x);
        }
    }
    // Include endpoint and legacy sample texels, including degenerate UV faces.
    for(const [u,v] of points)visit(clamp(Math.floor(v),0,SIZE-1)*SIZE+clamp(Math.floor(u),0,SIZE-1));
    visit(model.samples[face*2+1]*SIZE+model.samples[face*2]);
}

export function paintMask(model) {
    const mask=new Uint8Array(SIZE*SIZE);
    for(let f=0;f<model.faceCount;f++)visitFaceTexels(model,f,index=>mask[index]=1);
    mask[0]=1; // White texel used by the unpainted faces, not an editable panel.
    return mask;
}

export function clipToCar(pixels,mask) {
    for(let i=0;i<mask.length;i++)if(!mask[i])pixels.fill(0,i*4,i*4+4);
    pixels.set([255,255,255,255],0);
    return pixels;
}

export function templatePixels(model,colorForFace) {
    const pixels=new Uint8ClampedArray(SIZE*SIZE*4);
    for(let f=0;f<model.faceCount;f++) {
        if(!model.paintable[f])continue;
        const color=colorForFace(f);
        visitFaceTexels(model,f,index=>pixels.set([color>>>16&255,color>>>8&255,color&255,255],index*4));
    }
    pixels.set([255,255,255,255],0);
    return pixels;
}
// Reproject a v1 PNG into each v2 face's private UV rectangle. Old game saves
// keep using v1; importing a PNG into the workbench opts into this new layout.
export function migrateLegacyPixels(model, source) {
    if (!model.legacyUvs || source.length !== 512*512*4) throw new Error('Expected a 512 x 512 legacy atlas');
    const result=new Uint8ClampedArray(SIZE*SIZE*4);
    for(let f=0;f<model.faceCount;f++)if(model.paintable[f]) {
        const at=f*8, loX=model.uvs[at]*SIZE, loY=model.uvs[at+1]*SIZE;
        const dx=(model.uvs[at+2]-model.uvs[at])*SIZE,dy=(model.uvs[at+5]-model.uvs[at+1])*SIZE;
        visitFaceTexels(model,f,index=>{
            const x=index%SIZE,y=Math.floor(index/SIZE),u=clamp((x+.5-loX)/dx,0,1),v=clamp((y+.5-loY)/dy,0,1);
            const vertices=v<=u?[0,1,2]:[0,2,3], weights=v<=u?[1-u,u-v,v]:[1-v,u,v-u];
            let oldU=0,oldV=0;
            for(let i=0;i<3;i++){oldU+=weights[i]*model.legacyUvs[at+vertices[i]*2];oldV+=weights[i]*model.legacyUvs[at+vertices[i]*2+1];}
            const from=(clamp(Math.floor(oldV*512),0,511)*512+clamp(Math.floor(oldU*512),0,511))*4;
            result.set(source.subarray(from,from+4),index*4);
        });
    }
    result.set([255,255,255,255],0);return result;
}
export class History {
    constructor(limit = 40) { this.limit = limit; this.undo = []; this.redo = []; }
    push(state) { this.undo.push(JSON.stringify(state)); if (this.undo.length > this.limit) this.undo.shift(); this.redo = []; }
    back(state) { if (!this.undo.length) return null; this.redo.push(JSON.stringify(state)); return JSON.parse(this.undo.pop()); }
    forward(state) { if (!this.redo.length) return null; this.undo.push(JSON.stringify(state)); return JSON.parse(this.redo.pop()); }
}
