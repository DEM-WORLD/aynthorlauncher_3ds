// Hand-drawn art for the DEM ink themes. Every line is a brush stroke with uneven pressure and a dry tail, made once and kept as a picture.
const Ink=(()=>{
const rng=s=>()=>(s=(s*16807)%2147483647)/2147483647;
const noise=seed=>{const r=rng(seed*7919+13),a=Array.from({length:64},r);return t=>{t=((t%64)+64)%64;const i=t|0,f=t-i,u=f*f*(3-2*f);return a[i]*(1-u)+a[(i+1)%64]*u}};
const canvas=(w,h,k,f)=>{const c=document.createElement('canvas');c.width=Math.ceil(w*k);c.height=Math.ceil(h*k);const x=c.getContext('2d');x.scale(k,k);x.lineCap=x.lineJoin='round';f(x,w,h);return c};
// even spacing along a rough list of points
const even=(P,st)=>{const o=[P[0]];let left=st;for(let i=1;i<P.length;i++){let a=P[i-1];const b=P[i];let d=Math.hypot(b[0]-a[0],b[1]-a[1]);while(d>=left){const t=left/d;a=[a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t];o.push(a);d-=left;left=st}left-=d}return o};
const curve=(...q)=>{const o=[];for(let i=0;i+3<q.length;i+=3)for(let j=0;j<=40;j++){const t=j/40,u=1-t,k=[u*u*u,3*u*u*t,3*u*t*t,t*t*t];o.push([0,1].map(n=>k.reduce((s,v,m)=>s+v*q[i+m][n],0)))}return o};
const line=(a,b,sag=0)=>curve(a,[a[0]+(b[0]-a[0])*.33-(b[1]-a[1])*sag,a[1]+(b[1]-a[1])*.33+(b[0]-a[0])*sag],[a[0]+(b[0]-a[0])*.66-(b[1]-a[1])*sag,a[1]+(b[1]-a[1])*.66+(b[0]-a[0])*sag],b);
const round=(cx,cy,w,h,r,from=0,over=0)=>{const o=[];const side=(x0,y0,x1,y1)=>{for(let i=0;i<=24;i++)o.push([x0+(x1-x0)*i/24,y0+(y1-y0)*i/24])},arc=(x,y,a)=>{for(let i=0;i<=16;i++){const t=a+i/16*Math.PI/2;o.push([x+r*Math.cos(t),y+r*Math.sin(t)])}};
 side(cx-w+r,cy-h,cx+w-r,cy-h);arc(cx+w-r,cy-h+r,-Math.PI/2);side(cx+w,cy-h+r,cx+w,cy+h-r);arc(cx+w-r,cy+h-r,0);side(cx+w-r,cy+h,cx-w+r,cy+h);arc(cx-w+r,cy+h-r,Math.PI/2);side(cx-w,cy+h-r,cx-w,cy-h+r);arc(cx-w+r,cy-h+r,Math.PI);
 const e=even(o,1),n=e.length,s=Math.floor(from*n);return Array.from({length:Math.floor(n*(1+over))},(_,i)=>{const p=e[(s+i)%n],k=Math.max(0,i/n-1)/Math.max(over,.001);return[p[0]+k*over*-14*0,p[1]-k*3]})};
// one stroke: pressure changes along it, the edge is rough, and the tail breaks into bristles
function brush(x,P,w,o={}){const{seed=1,dry=.25,tip=.5,rough=.09,press=.45,color}=o;const m=x.getTransform(),W=x.canvas.width,H=x.canvas.height,L=document.createElement('canvas');L.width=W;L.height=H;const y=L.getContext('2d');y.setTransform(m);y.fillStyle=y.strokeStyle=color||x.fillStyle;y.lineCap=y.lineJoin='round';
 const step=Math.max(.6,w*.12),E=even(P,step),n=E.length;if(n<3)return;const na=noise(seed),nb=noise(seed+50),nc=noise(seed+90),r=rng(seed*31+7),len=n*step;
 const nor=i=>{const a=E[Math.max(0,i-1)],b=E[Math.min(n-1,i+1)],d=Math.hypot(b[0]-a[0],b[1]-a[1])||1;return[-(b[1]-a[1])/d,(b[0]-a[0])/d]};
 const wide=i=>{const t=i/(n-1),s=t*len/w,inn=Math.min(1,s/1.1),out=Math.min(1,(1-t)*len/w/2.2);return w*.5*(1-press*.5+press*(na(s*.32)-.5)*1.6)*(1-(1-Math.sqrt(1-(1-inn)*(1-inn)))*(1-tip*.6))*(tip+(1-tip)*Math.sqrt(out))};
 const A=[],B=[];for(let i=0;i<n;i++){const N=nor(i),q=wide(i),s=i*step/w,ja=(nb(s*2.6)-.5)*w*rough*2,jb=(nc(s*2.6)-.5)*w*rough*2;A.push([E[i][0]+N[0]*(q+ja),E[i][1]+N[1]*(q+ja)]);B.push([E[i][0]-N[0]*(q+jb),E[i][1]-N[1]*(q+jb)])}
 y.beginPath();A.forEach((p,i)=>i?y.lineTo(...p):y.moveTo(...p));B.reverse().forEach(p=>y.lineTo(...p));y.closePath();y.fill();y.lineWidth=w*.05;y.stroke();
 if(dry>0){ // comb the tail into separate bristles, each lifting off the paper at its own moment
  y.globalCompositeOperation='destination-out';const k=Math.round(7+w*.42);for(let j=0;j<=k;j++){const off=j/k*2-1,lift=1-dry*(.08+.5*r()*r()),a=1-dry*(.45+.75*r());for(const[from,to,z]of[[lift-.004,1,1.5],[a,lift,.18+.5*r()]]){y.lineWidth=2*w/k*z*.62;y.lineCap=z>1?'butt':'round';y.beginPath();let on=false;const past=z>1?4:0;for(let i=Math.max(0,Math.floor(from*(n-1)));i<=to*(n-1)+past;i++){const c=Math.min(n-1,i),N=nor(c),q=(wide(c)*1.02+(z>1?w*.06:0))*off,go=(i-c)*step;const p=[E[c][0]+N[0]*q+N[1]*go,E[c][1]+N[1]*q-N[0]*go];on?y.lineTo(...p):(y.moveTo(...p),on=true)}y.stroke()}}
  y.globalCompositeOperation='source-over'}
 x.save();x.setTransform(1,0,0,1,0,0);x.drawImage(L,0,0);x.restore()}
// a filled shape with a hand-cut edge
function cut(x,P,amp,seed,color){const E=even(P,Math.max(1,amp*1.3)),n=noise(seed),m=noise(seed+9);x.fillStyle=color;x.beginPath();E.forEach((p,i)=>{const a=E[(i+E.length-1)%E.length],b=E[(i+1)%E.length],d=Math.hypot(b[0]-a[0],b[1]-a[1])||1,t=i/E.length,o=(n(t*21)-.5)*amp*1.7+(m(t*52)-.5)*amp*.6;x.lineTo(p[0]-(b[1]-a[1])/d*o,p[1]+(b[0]-a[0])/d*o)});x.closePath();x.fill()}
const dots=(x,w,h,st,color,f)=>{x.fillStyle=color;for(let r=0,b=0;b<h+st;b+=st*.5,r++)for(let a=(r%2)*st*.5;a<w+st;a+=st){const q=f(a,b)*st*.5;if(q>.25){x.beginPath();x.arc(a,b,q,0,7);x.fill()}}};
// a flung splat: body, thrown arms and loose drops
function splat(x,cx,cy,r,seed,color,o={}){const q=rng(seed*97+3),{n=22,len=.62,body=.62,lean=null,thin=1}=o;x.fillStyle=color;const pts=[];for(let i=0;i<n;i++)pts.push([i/n*6.283+(q()-.5)*.12,q()]);x.beginPath();const N=noise(seed);for(let a=0;a<6.3;a+=.04){const k=r*(body+.2*N(a*3.1)+.07*N(a*9+20));x.lineTo(cx+Math.cos(a)*k,cy+Math.sin(a)*k)}x.fill();
 for(const[a,v]of pts){const pull=lean===null?1:.45+.95*Math.max(0,Math.cos(a-lean)),d=r*(body+.13+v*len*pull),w=r*(.045+.1*q())*thin,X=cx+Math.cos(a)*d,Y=cy+Math.sin(a)*d,nx=-Math.sin(a),ny=Math.cos(a),b=r*body;x.beginPath();x.moveTo(cx+Math.cos(a)*b+nx*w*1.9,cy+Math.sin(a)*b+ny*w*1.9);x.quadraticCurveTo(cx+Math.cos(a)*d*.8+nx*w*.3,cy+Math.sin(a)*d*.8+ny*w*.3,X+nx*w,Y+ny*w);x.arc(X,Y,w,a+Math.PI/2,a-Math.PI/2,true);x.quadraticCurveTo(cx+Math.cos(a)*d*.8-nx*w*.3,cy+Math.sin(a)*d*.8-ny*w*.3,cx+Math.cos(a)*b-nx*w*1.9,cy+Math.sin(a)*b-ny*w*1.9);x.fill();
  if(q()>.45){const e=d+r*(.14+q()*.3)*pull,z=w*(.25+q()*.5);x.beginPath();x.ellipse(cx+Math.cos(a)*e,cy+Math.sin(a)*e,z*1.7,z,a,0,7);x.fill()}}}
// the pen line around a shape, printed a little out of register like a cheap comic
function contour(c,wide,color,dx,dy){const W=c.width,H=c.height,o=document.createElement('canvas');o.width=W;o.height=H;const y=o.getContext('2d');for(let i=0;i<20;i++){const a=i/20*6.283;y.drawImage(c,Math.cos(a)*wide,Math.sin(a)*wide)}y.globalCompositeOperation='destination-out';y.drawImage(c,0,0);y.globalCompositeOperation='source-in';y.fillStyle=color;y.fillRect(0,0,W,H);const z=document.createElement('canvas');z.width=W;z.height=H;const q=z.getContext('2d');q.drawImage(c,0,0);q.drawImage(o,dx,dy);return z}
return{contour,rng,noise,canvas,even,curve,line,round,brush,cut,dots,splat}})();
