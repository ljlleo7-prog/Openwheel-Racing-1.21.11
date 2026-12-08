import * as THREE from 'three';
import {SIZE,clamp} from './core.mjs';
import {MeshBVH} from 'three-mesh-bvh';

// Bake a camera-projected image into the existing independent UV patches.
// Source positions are the Java renderer's geometry; no UV orientation is guessed.
export class ModelImageProjector {
    constructor(model, renderer, scene, camera, mesh) {
        Object.assign(this,{model,renderer,scene,camera,mesh});
        const faces=[];for(let f=0;f<model.faceCount;f++)if(model.paintable[f])faces.push(f);
        const n=faces.length,positions=new Float32Array(n*12),bounds=new Float32Array(n*16),triangles=new Float32Array(n*4);
        const points=Array.from({length:4},()=>new Float32Array(n*12));
        const indices=new Uint32Array(n*6);
        faces.forEach((f,i)=>{
            const u=f*8,loX=model.uvs[u],loY=model.uvs[u+1],hiX=model.uvs[u+4],hiY=model.uvs[u+5];
            const corners=[[loX-.5/SIZE,loY-.5/SIZE],[hiX+.5/SIZE,loY-.5/SIZE],
                [hiX+.5/SIZE,hiY+.5/SIZE],[loX-.5/SIZE,hiY+.5/SIZE]];
            for(let v=0;v<4;v++){
                positions.set([...corners[v],0],i*12+v*3);
                bounds.set([loX,loY,hiX,hiY],i*16+v*4);
                triangles[i*4+v]=model.uvs[u+6]===hiX?1:0;
                for(let p=0;p<4;p++)points[p].set(model.positions.subarray(f*12+p*3,f*12+p*3+3),i*12+v*3);
            }
            indices.set([0,1,2,2,3,0].map(v=>i*4+v),i*6);
        });
        this.geometry=new THREE.BufferGeometry();
        this.geometry.setAttribute('position',new THREE.BufferAttribute(positions,3));
        this.geometry.setAttribute('patchBounds',new THREE.BufferAttribute(bounds,4));
        this.geometry.setAttribute('triangle',new THREE.BufferAttribute(triangles,1));
        points.forEach((data,i)=>this.geometry.setAttribute('point'+i,new THREE.BufferAttribute(data,3)));
        this.geometry.setIndex(new THREE.BufferAttribute(indices,1));
        // The BVH may reorder its index buffer. Give it a private index so the
        // renderer's original face IDs and UV lookup order never change.
        this.visibilityGeometry=new THREE.BufferGeometry();
        this.visibilityGeometry.setAttribute('position',mesh.geometry.getAttribute('position'));
        this.visibilityGeometry.setIndex(mesh.geometry.getIndex().clone());
        this.bvh=new MeshBVH(this.visibilityGeometry,{maxLeafTris:10});
        this.references=new Float32Array(SIZE*SIZE*3);const referenceIndices=[];
        for(const f of faces){
            const u=f*8,r=model.regions[model.panels[f]],loX=model.uvs[u]*SIZE,loY=model.uvs[u+1]*SIZE;
            const dx=(model.uvs[u+4]-model.uvs[u])*SIZE,dy=(model.uvs[u+5]-model.uvs[u+1])*SIZE;
            for(let y=r.y;y<r.y+r.height;y++)for(let x=r.x;x<r.x+r.width;x++){
                let s=clamp((x+.5-loX)/dx,0,1),t=clamp((y+.5-loY)/dy,0,1);
                if(model.uvs[u+6]===model.uvs[u+4]&&t>s)s=t=(s+t)/2;
                const verts=t<=s?[0,1,2]:[0,2,3],weights=t<=s?[1-s,s-t,t]:[1-t,s,t-s],index=y*SIZE+x;
                for(let ch=0;ch<3;ch++)this.references[index*3+ch]=verts.reduce((sum,v,i)=>sum+weights[i]*model.positions[f*12+v*3+ch],0);
                referenceIndices.push(index);
            }
        }
        this.referenceIndices=Uint32Array.from(referenceIndices);this.visibility=new Int8Array(SIZE*SIZE).fill(-1);
        this.ray=new THREE.Ray();this.rayDirection=new THREE.Vector3();this.rayPoint=new THREE.Vector3();
        this.material=new THREE.ShaderMaterial({side:THREE.DoubleSide,depthTest:false,depthWrite:false,blending:THREE.NoBlending,
            uniforms:{source:{value:null},projector:{value:new THREE.Matrix4()},frame:{value:new THREE.Vector2()},
                center:{value:new THREE.Vector2()},extent:{value:new THREE.Vector2()},angle:{value:0},mirror:{value:new THREE.Vector2()}},
            vertexShader:`attribute vec4 patchBounds;attribute float triangle;
                attribute vec3 point0;attribute vec3 point1;attribute vec3 point2;attribute vec3 point3;
                varying vec4 limits;varying float isTriangle;
                varying vec3 p0;varying vec3 p1;varying vec3 p2;varying vec3 p3;
                void main(){limits=patchBounds;isTriangle=triangle;p0=point0;p1=point1;p2=point2;p3=point3;
                    gl_Position=vec4(position.x*2.0-1.0,1.0-position.y*2.0,0.0,1.0);}`,
            fragmentShader:`uniform sampler2D source;uniform mat4 projector;
                uniform vec2 frame;uniform vec2 center;uniform vec2 extent;uniform float angle;uniform vec2 mirror;
                varying vec4 limits;varying float isTriangle;
                varying vec3 p0;varying vec3 p1;varying vec3 p2;varying vec3 p3;
                void main(){
                    vec2 atlas=vec2(gl_FragCoord.x,${SIZE}.0-gl_FragCoord.y)/${SIZE}.0;
                    vec2 st=clamp((atlas-limits.xy)/(limits.zw-limits.xy),0.0,1.0);
                    if(isTriangle>.5 && st.y>st.x)st=vec2((st.x+st.y)*.5);
                    vec3 world=st.y<=st.x?(1.0-st.x)*p0+(st.x-st.y)*p1+st.y*p2:
                        (1.0-st.y)*p0+st.x*p2+(st.y-st.x)*p3;
                    vec4 clip=projector*vec4(world,1.0);if(clip.w<=0.0)discard;
                    vec3 ndc=clip.xyz/clip.w;vec2 screenUv=ndc.xy*.5+.5;
                    if(any(lessThan(screenUv,vec2(0.0)))||any(greaterThanEqual(screenUv,vec2(1.0)))||ndc.z<-1.0||ndc.z>1.0)discard;
                    vec2 pixel=vec2(screenUv.x,1.0-screenUv.y)*frame-center;
                    float co=cos(angle),si=sin(angle);
                    vec2 uv=vec2(co*pixel.x+si*pixel.y,-si*pixel.x+co*pixel.y)/extent+.5;
                    if(any(lessThan(uv,vec2(0.0)))||any(greaterThanEqual(uv,vec2(1.0))))discard;
                    uv=mix(uv,1.0-uv,mirror);
                    gl_FragColor=texture2D(source,uv);
                }`});
        this.bakeScene=new THREE.Scene();this.bakeScene.add(new THREE.Mesh(this.geometry,this.material));
        this.bakeCamera=new THREE.Camera();
        this.target=new THREE.WebGLRenderTarget(SIZE,SIZE,{depthBuffer:false,minFilter:THREE.NearestFilter,magFilter:THREE.NearestFilter});
    }
    invalidateVisibility(){this.visibility.fill(-1);}
    setSource(image){
        if(this.sourceImage===image)return;
        this.sourceTexture?.dispose();this.sourceImage=image;
        const bytes=new Uint8Array(image.data.buffer,image.data.byteOffset,image.data.byteLength);
        this.sourceTexture=new THREE.DataTexture(bytes,image.width,image.height,THREE.RGBAFormat);
        this.sourceTexture.flipY=false;this.sourceTexture.minFilter=this.sourceTexture.magFilter=THREE.NearestFilter;
        this.sourceTexture.generateMipmaps=false;this.sourceTexture.colorSpace=THREE.NoColorSpace;this.sourceTexture.needsUpdate=true;
        this.material.uniforms.source.value=this.sourceTexture;
    }
    bake(image,item,width,height){
        this.setSource(image);
        const u=this.material.uniforms,c=this.camera;
        c.updateMatrixWorld();u.projector.value.multiplyMatrices(c.projectionMatrix,c.matrixWorldInverse);
        u.frame.value.set(width,height);
        u.center.value.set(item.x+item.w/2,item.y+item.h/2);u.extent.value.set(item.w,item.h);
        u.angle.value=item.angle*Math.PI/180;u.mirror.value.set(item.flipX?1:0,item.flipY?1:0);
        const prior=this.renderer.getRenderTarget(),raw=new Uint8Array(SIZE*SIZE*4);
        try{this.renderer.setRenderTarget(this.target);this.renderer.clear();this.renderer.render(this.bakeScene,this.bakeCamera);
            this.renderer.readRenderTargetPixels(this.target,0,0,SIZE,SIZE,raw);
        }finally{this.renderer.setRenderTarget(prior);}
        const pixels=new Uint8ClampedArray(raw.length);let count=0;
        for(let y=0;y<SIZE;y++)pixels.set(raw.subarray((SIZE-1-y)*SIZE*4,(SIZE-y)*SIZE*4),y*SIZE*4);
        for(const index of this.referenceIndices){
            const at=index*4;if(!pixels[at+3])continue;
            if(this.visibility[index]<0){
                this.rayPoint.fromArray(this.references,index*3);
                this.rayDirection.subVectors(this.rayPoint,c.position);const distance=this.rayDirection.length();
                this.ray.set(c.position,this.rayDirection.normalize());
                this.visibility[index]=this.bvh.raycastFirst(this.ray,THREE.DoubleSide,0,Math.max(0,distance-.001))?0:1;
            }
            if(!this.visibility[index])pixels.fill(0,at,at+4);else count++;
        }
        return {pixels,count};
    }
}
