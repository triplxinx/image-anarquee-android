'use strict';

window.ImageRenderer = (() => {
  const tools = {
    exposure:['Exposure',-2,2,.05,.4], contrast:['Contrast',-70,70,1,18],
    warmth:['White balance',-65,65,1,16], curve:['Midtone curve',-75,75,1,20],
    hue:['Hue',-180,180,1,25], saturation:['Saturation',-100,100,1,20], lightness:['Lightness',-50,50,1,12],
    crop:['Center crop',0,35,1,8], rotate:['Straighten',-45,45,.25,5], perspective:['Perspective',-30,30,1,12],
    radial:['Radial exposure',-2,2,.05,.6], brush:['Brush exposure',-2,2,.05,.6],
    heal:['Spot repair',1,24,1,8], grain:['Film grain',0,50,1,18],
    glow:['Glow',0,100,1,38], glitch:['Glitch',0,100,1,32],
    ripple:['Displacement',0,100,1,36], blend:['Double exposure',0,100,1,40]
  };
  const colorTools=new Set(['exposure','contrast','warmth','curve','hue','saturation','lightness','radial','brush','grain']);
  const clamp=(n,min,max)=>Math.min(max,Math.max(min,n));
  const size=(asset,budget,maxSide)=>{
    const scale=Math.min(1,maxSide/Math.max(asset.width,asset.height),Math.sqrt(budget/(asset.width*asset.height)));
    return [Math.max(1,Math.round(asset.width*scale)),Math.max(1,Math.round(asset.height*scale))];
  };
  function canvas(w,h){
    const surface=document.createElement('canvas');
    surface.width=w;surface.height=h;
    return surface;
  }
  const context=surface=>surface.getContext('2d',{willReadFrequently:true});
  function image(source,width,height){
    const surface=canvas(width,height);
    context(surface).drawImage(source,0,0,width,height);
    return surface;
  }
  function colorTable(layer){
    const {type,value:v}=layer;
    if(!['exposure','contrast','curve','warmth','lightness'].includes(type))return null;
    const tables=Array.from({length:3},()=>new Uint8ClampedArray(256));
    const gain=2**v, curve=2**(-v/62), contrast=(100+v)/(100-v);
    const warmth=[v,v*.12,-v];
    for(let channel=0;channel<3;channel++){
      for(let c=0;c<256;c++){
        switch(type){
          case 'exposure':tables[channel][c]=c*gain;break;
          case 'contrast':tables[channel][c]=128+(c-128)*contrast;break;
          case 'curve':tables[channel][c]=255*(c/255)**curve;break;
          case 'warmth':tables[channel][c]=c+warmth[channel];break;
          default:tables[channel][c]=v>0?c+(255-c)*v/50:c*(1+v/50);
        }
      }
    }
    return tables;
  }
  function pixelPass(ctx,layer){
    const w=ctx.canvas.width,h=ctx.canvas.height, pixels=ctx.getImageData(0,0,w,h), d=pixels.data;
    const v=layer.value, factor=2**v, tables=colorTable(layer);
    const angle=layer.type==='hue'?v*Math.PI/180:0, saturation=layer.type==='saturation'?1+v/100:1;
    const scale=Math.cos(angle)*saturation, offset=Math.sin(angle)*saturation/Math.sqrt(3);
    const masked=layer.type==='radial'||layer.type==='brush';
    const mask=masked?makeMask(w,h,layer):null;
    for(let i=0;i<d.length;i+=4){
      const r=d[i],g=d[i+1],b=d[i+2];
      if(tables){
        d[i]=tables[0][r];d[i+1]=tables[1][g];d[i+2]=tables[2][b];
      }else if(mask){
        const gain=1+(factor-1)*mask[i+3]/255;
        d[i]=r*gain;d[i+1]=g*gain;d[i+2]=b*gain;
      }else if(layer.type==='grain'){
        let n=Math.imul(i/4+(layer.seed||1),1597334677);
        n=Math.imul(n^(n>>>16),2246822519);
        const grain=((n>>>24)/255-.5)*v*2;
        d[i]=r+grain;d[i+1]=g+grain;d[i+2]=b+grain;
      }else{
        const l=(r+g+b)/3;
        d[i]=l+(r-l)*scale+(g-b)*offset;
        d[i+1]=l+(g-l)*scale+(b-r)*offset;
        d[i+2]=l+(b-l)*scale+(r-g)*offset;
      }
    }
    ctx.putImageData(pixels,0,0);
  }
  function makeMask(w,h,layer){
    const surface=canvas(w,h), ctx=context(surface);
    const radius=(layer.radius||.14)*Math.min(w,h);
    const points=layer.type==='radial'?[layer.center]:layer.points||[];
    for(const [x,y] of points){
      const px=x*w,py=y*h,gradient=ctx.createRadialGradient(px,py,radius*.35,px,py,radius);
      gradient.addColorStop(0,'white');gradient.addColorStop(1,'transparent');
      ctx.fillStyle=gradient;ctx.fillRect(px-radius,py-radius,radius*2,radius*2);
    }
    const data=ctx.getImageData(0,0,w,h).data;
    surface.width=1;surface.height=1;
    return data;
  }
  function heal(ctx,layer){
    const w=ctx.canvas.width,h=ctx.canvas.height, radius=layer.value/100*Math.min(w,h);
    for(const [nx,ny] of layer.points||[]){
      const x=nx*w,y=ny*h,side=Math.max(2,Math.ceil(radius*2));
      const patch=canvas(side,side), p=context(patch);
      const sx=clamp(x+(x+radius*3<w?radius*1.35:-radius*2.7),0,Math.max(0,w-side));
      const sy=clamp(y-radius,0,Math.max(0,h-side));
      p.drawImage(ctx.canvas,sx,sy,side,side,0,0,side,side);
      p.globalCompositeOperation='destination-in';
      const falloff=p.createRadialGradient(side/2,side/2,side*.22,side/2,side/2,side/2);
      falloff.addColorStop(0,'white');falloff.addColorStop(1,'transparent');
      p.fillStyle=falloff;p.fillRect(0,0,side,side);
      ctx.drawImage(patch,x-radius,y-radius);
      patch.width=1;patch.height=1;
    }
  }
  async function render(source,layers,{before=false,budget=950000,maxSide=1050,overlays=new Map()}={}){
    const [w,h]=size(source,budget,maxSide);
    let surface=image(source,w,h);
    if(before)return surface;
    for(const layer of layers){
      if(!layer.enabled||!(layer.type in tools))continue;
      const ctx=context(surface), v=layer.value;
      if(colorTools.has(layer.type))pixelPass(ctx,layer);
      else if(layer.type==='heal')heal(ctx,layer);
      else if(layer.type==='blend'&&overlays.has(layer.asset)){
        ctx.save();ctx.globalAlpha=v/100;
        const other=overlays.get(layer.asset), scale=Math.max(w/other.width,h/other.height);
        const width=other.width*scale,height=other.height*scale;
        ctx.drawImage(other,(w-width)/2,(h-height)/2,width,height);ctx.restore();
      }else if(layer.type==='glow'){
        const copy=image(surface,w,h);
        ctx.save();ctx.globalCompositeOperation='screen';ctx.globalAlpha=v/150;
        ctx.filter='blur('+Math.max(1,Math.min(w,h)*v/3500)+'px)';
        ctx.drawImage(copy,0,0);ctx.restore();copy.width=1;copy.height=1;
      }else if(['crop','rotate','perspective','glitch','ripple'].includes(layer.type)){
        const output=canvas(w,h), out=context(output);
        if(layer.type==='crop'){
          const pad=v/100;out.drawImage(surface,w*pad,h*pad,w*(1-2*pad),h*(1-2*pad),0,0,w,h);
        }else if(layer.type==='rotate'){
          const a=v*Math.PI/180;
          const scale=Math.cos(a)+Math.abs(Math.sin(a))*Math.max(w/h,h/w);
          out.translate(w/2,h/2);out.rotate(a);out.scale(scale,scale);out.drawImage(surface,-w/2,-h/2);
        }else{
          const step=Math.max(1,Math.round(h/(layer.type==='glitch'?44:500)));
          for(let y=0;y<h;y+=step){
            const sh=Math.min(step,h-y), t=y/Math.max(1,h-1);
            if(layer.type==='perspective'){
              const width=w*(1-Math.abs(v/100)*(v>=0?t:1-t)*.7);
              out.drawImage(surface,(w-width)/2,y,width,sh,0,y,w,sh);
            }else{
              const n=Math.sin((y/step+(layer.seed||1))*17.73)*937.7;
              const shift=Math.round(w*v/1800*(layer.type==='ripple'?Math.sin(t*29+(layer.seed||1)):(n-Math.floor(n)-.5)*2));
              if (shift&&Math.abs(shift)<w){
                const cut=Math.abs(shift);
                if(shift>0){
                  out.drawImage(surface,0,y,w-cut,sh,cut,y,w-cut,sh);
                  out.drawImage(surface,w-cut,y,cut,sh,0,y,cut,sh);
                }else{
                  out.drawImage(surface,cut,y,w-cut,sh,0,y,w-cut,sh);
                  out.drawImage(surface,0,y,cut,sh,w-cut,y,cut,sh);
                }
              }else out.drawImage(surface,0,y,w,sh,0,y,w,sh);
            }
          }
        }
        surface.width=1;surface.height=1;surface=output;
      }
      if(budget>1000000)await new Promise(resolve=>setTimeout(resolve,0));
    }
    return surface;
  }
  return {tools,render,size};
})();
