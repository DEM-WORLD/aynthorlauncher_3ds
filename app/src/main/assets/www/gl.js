// The glass renderer. Everything here is plain fragment shading, written in GLSL ES 3.00, the same language Android's own OpenGL ES 3 uses.
const VS=`#version 300 es
in vec2 a;uniform vec4 uBox;uniform vec2 uRes;out vec2 p;
void main(){p=uBox.xy+a*uBox.zw;gl_Position=vec4(p.x/uRes.x*2.-1.,1.-p.y/uRes.y*2.,0,1);}`;
const HEAD=`#version 300 es
precision highp float;precision highp sampler2D;in vec2 p;out vec4 o;uniform vec2 uRes;uniform vec4 uBox;
vec2 uv(vec2 q){return vec2(q.x/uRes.x,1.-q.y/uRes.y);}
float box(vec2 q,vec2 h,float r){r=min(r,min(h.x,h.y));vec2 a=abs(q)-h+r,m=max(a,0.);return min(max(a.x,a.y),0.)+pow(pow(m.x,2.5)+pow(m.y,2.5),.4)-r;}
`;
const FS={
 // a picture (or flat color) in a rounded square
 img:HEAD+`uniform sampler2D uT;uniform vec4 uUV,uCol;uniform float uR,uA,uFlat;uniform vec2 uClip;
void main(){vec2 f=(p-uBox.xy)/uBox.zw;vec4 c=mix(texture(uT,uUV.xy+f*uUV.zw),uCol,uFlat);float d=box(p-uBox.xy-uBox.zw*.5,uBox.zw*.5,uR);
 float k=(uR>0.?clamp(.5-d,0.,1.):1.)*uA*step(uClip.x,p.x)*step(p.x,uClip.y);o=vec4(c.rgb*mix(1.,c.a,uFlat),c.a)*k;}`,
 // hand-drawn art: can sit at a slight angle and be wiped on by a brush from the left
 hand:HEAD+`uniform sampler2D uT;uniform float uA,uRot,uRev;uniform vec2 uC,uS2;void main(){vec2 q=p-uC;float c=cos(uRot),s=sin(uRot);q=vec2(c*q.x+s*q.y,c*q.y-s*q.x);vec2 f=q/uS2*.5+.5;if(f.x<0.||f.y<0.||f.x>1.||f.y>1.)discard;
 float e=uRev*1.35-.18+.05*sin(f.y*23.)+.045*sin(f.y*61.+2.)+.03*sin(f.y*137.);float k=uRev>=1.?1.:clamp((e-f.x)*90.,0.,1.);o=texture(uT,f)*uA*k;}`,
 // live ink: drops and strokes that run together, flat color, with a pen line printed slightly off
 ink:HEAD+`uniform vec4 uS4[20];uniform float uW[20];uniform int uN;uniform vec4 uR,uCol,uLine;uniform float uRad,uK,uRough,uSeed,uPx,uLw;uniform vec2 uOff;
float h1(vec2 q){return fract(sin(dot(q,vec2(127.1,311.7)))*43758.5);}
float vn(vec2 q){vec2 i=floor(q),f=fract(q);f=f*f*(3.-2.*f);return mix(mix(h1(i),h1(i+vec2(1,0)),f.x),mix(h1(i+vec2(0,1)),h1(i+vec2(1,1)),f.x),f.y);}
float map(vec2 q){float d=1e4;if(uR.z>0.){vec2 a=abs(q-uR.xy)-uR.zw+uRad;d=min(max(a.x,a.y),0.)+length(max(a,0.))-uRad;}
 for(int i=0;i<uN;i++){vec2 a=uS4[i].xy,b=uS4[i].zw-a,r=q-a;float t=clamp(dot(r,b)/max(dot(b,b),1e-4),0.,1.),e=length(r-b*t)-uW[i];float h=max(uK-abs(d-e),0.)/uK;d=min(d,e)-h*h*uK*.25;}
 return d+(vn(q/(uPx*9.)+uSeed)-.5)*uRough*2.+(vn(q/(uPx*2.6)+uSeed*3.)-.5)*uRough*.5;}
void main(){float d=map(p),k=clamp(.5-d,0.,1.)*uCol.a;vec3 c=uCol.rgb;vec4 r=vec4(c*k,k);
 float e=abs(map(p-uOff)+uLw*-.5)-uLw*(.32+.36*vn(p/(uPx*14.)+uSeed+7.));float l=clamp(.5-e,0.,1.)*uLine.a*uCol.a;o=vec4(uLine.rgb*l+r.rgb*(1.-l),l+r.a*(1.-l));}`,
 // a picture on a plate that is turned away from you. uM goes from the screen back to the picture
 tilt:HEAD+`uniform sampler2D uT;uniform mat3 uM;uniform float uA,uDim,uFade,uAr,uRr;void main(){vec3 h=uM*vec3(p,1.);vec2 f=h.xy/h.z;vec2 q=(f-.5)*vec2(uAr,1.);float d=box(q,vec2(uAr,1.)*.5,uRr),e=max(fwidth(d),1e-5);
 float k=clamp(.5-d/e,0.,1.)*uA;if(k<=.003)discard;if(uFade>0.)k*=pow(clamp((f.y-1.+uFade)/uFade,0.,1.),1.6);vec4 c=texture(uT,clamp(f,0.,1.));o=vec4(c.rgb*uDim,c.a)*k;}`,
 // soft light or soft shadow
 soft:HEAD+`uniform vec4 uCol;void main(){vec2 f=(p-uBox.xy)/uBox.zw*2.-1.;float k=exp(-dot(f,f)*3.2)-.04;k=max(k,0.)*uCol.a;float n=k>.004?(fract(sin(dot(gl_FragCoord.xy,vec2(12.9898,78.233)))*43758.5453)-.5)/170.:0.;o=vec4(max(uCol.rgb*k+n,0.),k);}`,
 add:HEAD+`uniform vec4 uCol;void main(){vec2 f=(p-uBox.xy)/uBox.zw*2.-1.;float k=max(exp(-dot(f,f)*3.2)-.04,0.)*uCol.a;o=vec4(uCol.rgb*k,0.);}`,
 down:HEAD+`uniform sampler2D uT;uniform vec2 uPx;void main(){vec2 u=uv(p);o=(texture(uT,u)*4.+texture(uT,u+uPx)+texture(uT,u-uPx)+texture(uT,u+vec2(uPx.x,-uPx.y))+texture(uT,u-vec2(uPx.x,-uPx.y)))/8.;}`,
 up:HEAD+`uniform sampler2D uT;uniform vec2 uPx;void main(){vec2 u=uv(p),h=uPx*2.;o=(texture(uT,u+vec2(-h.x,0))+texture(uT,u+vec2(h.x,0))+texture(uT,u+vec2(0,h.y))+texture(uT,u-vec2(0,h.y))+2.*(texture(uT,u+uPx)+texture(uT,u-uPx)+texture(uT,u+vec2(uPx.x,-uPx.y))+texture(uT,u-vec2(uPx.x,-uPx.y))))/12.;}`,
 copy:HEAD+`uniform sampler2D uT;void main(){o=texture(uT,uv(p));}`,
 // a pane of glass: one shape, or two that pull together like drops
 glass:HEAD+`uniform sampler2D uS,uB,uH;uniform vec4 uR,uR2,uTint,uTint2;uniform float uRad,uRad2,uK,uBez,uIor,uBlur,uDisp,uAlpha,uShadow,uMag,uCorner,uPx,uFlip;uniform vec3 uAcc;uniform vec2 uL,uClip;
float d1,d2;
float map(vec2 q){d1=box(q-uR.xy,uR.zw,uRad);if(uR2.z<=0.)return d1;d2=box(q-uR2.xy,uR2.zw,uRad2);float h=max(uK-abs(d1-d2),0.)/uK;return min(d1,d2)-h*h*uK*.25;}
vec3 S(vec2 q){vec2 u=uv(q);vec3 a=texture(uS,u).rgb;if(uBlur<=0.)return a;vec3 b=texture(uB,u).rgb;return uBlur<.5?mix(a,b,uBlur*2.):mix(b,texture(uH,u).rgb,uBlur*2.-1.);}
void main(){if(p.x<uClip.x||p.x>uClip.y)discard;
 float dx=map(p+vec2(1,0))-map(p-vec2(1,0)),dy=map(p+vec2(0,1))-map(p-vec2(0,1)),d=map(p);vec2 g=vec2(dx,dy);g/=max(length(g),1e-4);
 float in_=clamp(.5-d,0.,1.),lit=dot(g,uL)*uFlip,front=pow(max(lit,0.),1.7),rear=pow(max(-lit,0.),2.2);
 float sh=0.;vec3 cau=vec3(0);
 if(d>-1.){float ds=map(p-vec2(0,uPx*2.6));sh=uShadow*(.7*exp(-max(ds,0.)/(uPx*4.))+.3*exp(-max(ds,0.)/(uPx*1.2)));cau=uShadow*.5*pow(max(-dot(g,uL),0.),4.)*exp(-max(d,0.)/(uPx*2.4))*mix(vec3(1),uAcc,.45);}
 vec3 col=vec3(0);
 if(in_>0.){
  float t=clamp(-d/uBez,0.,1.),q=1.-t,f=1.-sqrt(max(1.-q*q,0.));               // how steep the curved edge is here
  vec2 c=uR.xy,b=c+(p-c)/uMag,off=-g*f*uIor;                                     // steeper edge, more bending, always toward the middle
  if(uDisp>0.)col=vec3(S(b+off*(1.+uDisp)).r,S(b+off).g,S(b+off*(1.-uDisp)).b);else col=S(b+off);
  vec3 nb=texture(uH,uv(p+g*uBez*2.6)).rgb;col=mix(col,nb*1.1+.03,q*q*q*.42);   // the edge mirrors what sits next to it
  float lum=dot(col,vec3(.3,.59,.11));col=mix(vec3(lum),col,1.16);
  vec4 tn=uR2.z>0.?mix(uTint,uTint2,smoothstep(-.6,.6,(d1-d2)/max(uK,1.))):uTint;col=mix(col,tn.rgb,tn.a);
  col+=dot((p-c)/uR.zw,uL)*.022*uFlip;
  float line=exp(-pow((-d-.55*uPx)/(.42*uPx),2.)),wide=exp(d/(uBez*.3));
  float well=exp(-pow((-d-2.6*uPx)/(1.5*uPx),2.));col*=1.-well*(.1+.16*(1.-front))-line*(1.-front)*(1.-rear)*.12;col+=line*(front*1.1+rear*.6+.05)+wide*(front*.12+rear*.07);float glint=pow(max(lit,0.),14.)*exp(-pow((-d-2.2*uPx)/(.9*uPx),2.));col+=glint*.8;
  if(uCorner>0.){vec2 a=abs(p-c)/uR.zw;float cm=smoothstep(.46,.6,min(a.x,a.y)),bd=exp(-pow((-d-3.1*uPx)/(1.75*uPx),2.));  // the 3DS corner brackets, as light caught in the corners
   col=mix(col,uAcc,clamp(bd*cm*uCorner*1.5,0.,1.));col+=uAcc*exp(-abs(-d-3.*uPx)/(4.*uPx))*cm*.22*uCorner+bd*cm*front*.5*uCorner;}
 }
 float al=in_*uAlpha;o=vec4(clamp(col,0.,1.)*al+cau*(1.-in_)*uAlpha,al+(1.-al)*sh*(1.-in_)*uAlpha);}`,
 // the block on the top screen: a real slab of glass with the icon set inside it
 hero:HEAD+`uniform sampler2D uS,uB,uH,uF0,uF1;uniform vec2 uC,uL;uniform float uSz,uIor,uDisp,uPx,uAlpha,uThick,uSolid;uniform vec3 uSide;uniform mat3 uM;uniform vec3 uAcc,uTn;
float sd(vec3 q){vec2 w=vec2(box(q.xy,vec2(.9),.24),abs(q.z)-uThick+.1);return min(max(w.x,w.y),0.)+length(max(w,0.))-.1;}
vec3 room(vec3 v,vec2 at){vec3 c=texture(uH,uv(clamp(at+vec2(v.x,-v.y)*uSz*1.6,vec2(2),uRes-2.))).rgb*(.92+.22*v.y);
 if(v.z>0.02){vec2 w=v.xy/v.z-vec2(uL.x,-uL.y)*.55;vec2 a=abs(w-vec2(0,.42))-vec2(.62,.24);float s=1.-smoothstep(0.,.07,max(a.x,a.y));s*=smoothstep(.0,.03,abs(w.x));c+=s*.95;}
 c+=.28*smoothstep(.6,1.,v.y);return c;}
void main(){vec2 P=(p-uC)/uSz;P.y=-P.y;vec3 ro=vec3(0,0,5.4),rd=normalize(vec3(P,-5.4)),O=ro*uM,D=rd*uM;float t=3.7,m=1e3;bool hit=false;
 for(int i=0;i<44;i++){float d=sd(O+D*t);m=min(m,d/t*5.4*uSz);if(d<.0015){hit=true;break;}t+=d;if(t>7.4)break;}
 float aa=hit?1.:clamp(1.-m*1.4,0.,1.);if(aa<=.02)discard;if(!hit)t-=.02;
 vec3 h=O+D*t;vec2 e=vec2(.004,0);vec3 n=normalize(vec3(sd(h+e.xyy)-sd(h-e.xyy),sd(h+e.yxy)-sd(h-e.yxy),sd(h+e.yyx)-sd(h-e.yyx))),N=uM*n;
 if(uSolid>.5){float fz=smoothstep(.55,.9,abs(n.z));vec3 sc=mix(uSide,uTn,fz);vec3 lv=normalize(vec3(uL.x,-uL.y,1.1));float df=.74+.32*max(dot(N,lv),0.);vec2 q=h.xy;float k=box(q,vec2(.76),.17);float ia=clamp(.5-k*uSz,0.,1.)*step(.9,abs(n.z));vec2 u=q/.76*.5+.5;u.y=1.-u.y;if(D.z>0.)u.x=1.-u.x;vec4 ic=D.z<0.?texture(uF0,u):texture(uF1,u);vec3 c=mix(sc*df,ic.rgb/max(ic.a,.001)*(.9+.1*df),ic.a*ia);float a2=aa*uAlpha;o=vec4(clamp(c,0.,1.)*a2,a2);return;}
 float F=.045+.955*pow(1.-clamp(-dot(rd,N),0.,1.),5.);vec3 ri=refract(D,n,1./1.46),rw=uM*ri;
 vec2 sp=vec2(rw.x,-rw.y)*uSz*1.5*uIor;vec3 bg=vec3(mix(texture(uS,uv(p+sp*(1.+uDisp))),texture(uB,uv(p+sp*(1.+uDisp))),.45).r,mix(texture(uS,uv(p+sp)),texture(uB,uv(p+sp)),.45).g,mix(texture(uS,uv(p+sp*(1.-uDisp))),texture(uB,uv(p+sp*(1.-uDisp))),.45).b);
 float side=smoothstep(.35,.95,1.-abs(n.z));vec3 col=mix(bg,uTn,.05);col=mix(col,col*mix(vec3(1),uAcc*1.5,.55),.75*side);col*=1.-.16*side*(.5-.5*N.y);
 float tp=-h.z/ri.z;if(tp>0.){vec2 q=(h+ri*tp).xy;float k=box(q,vec2(.735),.16);float ia=clamp(.5-k*uSz,0.,1.);vec2 u=q/.735*.5+.5;u.y=1.-u.y;if(D.z>0.)u.x=1.-u.x;
  vec4 ic=D.z<0.?texture(uF0,u):texture(uF1,u);col*=1.-.28*exp(-max(k,0.)*9.)*(1.-ia);col=mix(col,ic.rgb/max(ic.a,.001),ic.a*ia);}
 vec3 rf=room(reflect(rd,N),p);col=mix(col,rf,F)+max(rf-.95,0.)*.42;
 vec3 lv=normalize(vec3(uL.x,-uL.y,.55));col+=pow(max(dot(reflect(rd,N),lv),0.),60.)*.9;
 aa*=uAlpha;o=vec4(clamp(col,0.,1.)*aa,aa);}`
};
// live wallpapers: one scene in your own colors that runs on across both screens. Made small and shown large, so it costs little
const LIVE_FS=HEAD+`uniform float uT,uM;uniform vec4 uV;uniform vec3 uA,uB,uC;
float h1(vec2 q){q=fract(q*vec2(123.34,456.21));q+=dot(q,q+45.32);return fract(q.x*q.y);}
float vn(vec2 q){vec2 i=floor(q),f=fract(q);f=f*f*(3.-2.*f);return mix(mix(h1(i),h1(i+vec2(1,0)),f.x),mix(h1(i+vec2(0,1)),h1(i+vec2(1,1)),f.x),f.y);}
float fb(vec2 q){float a=.5,s=0.;for(int i=0;i<4;i++){s+=a*vn(q);q=q*2.03+7.1;a*=.5;}return s;}
float L(vec3 c){return dot(c,vec3(.3,.59,.11));}
void main(){vec2 w=(uV.xy+vec2(p.x/uRes.x,1.-p.y/uRes.y)*uV.zw)/400.;float t=uT,dk=step(L(uA),.4);vec3 c=uA,hi=mix(uC,vec3(1),.35);
 if(uM<.5){c=mix(uA,mix(uA,uB,.25),w.y);for(int i=0;i<6;i++){float k=float(i),y=.02+.17*k+.085*sin(w.x*(2.1+k*.37)+t*(.16+.03*k)+k*1.9)+.04*sin(w.x*5.3-t*.21+k*2.7),d=w.y-y;vec3 s=mix(mix(uB,uC,fract(k*.37+.1)),uA,.18+.1*k);float in_=smoothstep(-.003,.003,d);s*=mix(.72,1.12,exp(-max(d,0.)*9.));s+=hi*.22*exp(-max(d,0.)*46.);c=mix(c*(1.-.28*exp(-abs(min(d,0.))*16.)*(1.-in_)),s,in_*.86);}}
 else if(uM<1.5){c=mix(uA*mix(.95,.35,dk),mix(uA,uB,.2),clamp(w.y,0.,1.));vec2 g=floor(w*46.);float st=h1(g),sd=length(fract(w*46.)-vec2(h1(g+3.),h1(g+8.))*.7-.15);c+=dk*step(.86,st)*(.5+.4*sin(t*1.4+st*90.))*smoothstep(.055,.02,sd);for(int i=0;i<3;i++){float k=float(i),n=fb(vec2(w.x*1.7+k*4.,t*.045+k*3.)),y=.1+.36*n+.15*k,d=w.y-y;float a=(d<0.?exp(d*5.5):exp(-d*24.))*(.45+.55*vn(vec2(w.x*17.+n*9.,t*.35+k)))*(.6+.4*sin(t*.2+k*2.));vec3 s=mix(uC,uB,clamp(.2+k*.32+w.y*.4,0.,1.));c=mix(c,mix(c,s,.9)+s*.25*dk,clamp(a*.85,0.,1.));}}
 else if(uM<2.5){float f=0.;vec3 m=vec3(0);for(int i=0;i<9;i++){float k=float(i),q=.07+.055*h1(vec2(k,3.));vec2 b=vec2(.5+.46*sin(k*2.4+t*.07*(1.+.4*h1(vec2(k,1.)))),.54+.6*sin(t*(.09+.035*h1(vec2(k,2.)))+k*1.31));float v=q*q/max(dot(w-b,w-b),1e-4);f+=v;m+=v*mix(uB,uC,fract(k*.41));}m/=f;c=mix(uA,mix(uA,uB,.18),w.y);float e=smoothstep(.85,1.02,f);c+=m*.22*smoothstep(.2,1.,f)*(1.-e);m=m*mix(.82,1.08,smoothstep(1.,2.6,f))+hi*.18*(1.-smoothstep(1.,1.35,f));c=mix(c,m,e);}
 else if(uM<3.5){float n=fb(w*2.3+vec2(t*.012,3.)),n2=fb(w*3.1+vec2(9.,-t*.016)+n);c=mix(uA*mix(.97,.5,dk),mix(uB,uA,.35),smoothstep(.42,.85,n)*.75);c=mix(c,mix(uC,uA,.3),smoothstep(.55,.95,n2)*.5);for(int i=0;i<3;i++){float k=float(i),z=26.+k*22.;vec2 q=w*z+vec2(t*(.55-.14*k),t*.05)+k*31.,g=floor(q);float a=h1(g);if(a>.72){vec2 o=vec2(h1(g+3.),h1(g+9.))*.7+.15;float d=length(fract(q)-o);c=mix(c,mix(hi,vec3(1),.5)*dk+uC*(1.-dk)*.8,exp(-d*d*(130.-26.*k))*(.55+.45*sin(t*(.6+a)+a*80.)));}}}
 else if(uM<4.5){vec2 q=w*2.2;float a=fb(q+vec2(t*.03,-t*.022)),b=fb(q+vec2(a*2.6-t*.026,a*1.7+4.)),d=fb(q+vec2(b*2.9,b*2.1+t*.03)+9.);c=mix(uA,uB,smoothstep(.34,.74,d));c=mix(c,uC,smoothstep(.5,.8,b)*.72);c*=.86+.4*a;c+=hi*.12*smoothstep(.62,.8,d);}
 else if(uM<5.5){float h=.5;vec3 sk=mix(uA*mix(.97,.55,dk),mix(uB,uA,.25),smoothstep(0.,h,w.y));c=sk;vec2 s=w-vec2(.5,h-.09);float r=length(s),bar=step(.0,s.y)*step(fract(s.y*34.-t*.12),.16+s.y*2.6);c=mix(c,mix(hi,mix(uC,uB,.45),clamp(s.y*3.6+.5,0.,1.)),smoothstep(.172,.169,r)*(1.-bar));c+=uC*.2*exp(-max(r-.17,0.)*9.);if(w.y>h){float z=.07/(w.y-h+.004);vec2 g=vec2((w.x-.5)*z*7.,z*4.+t*.55);vec2 e=abs(fract(g)-.5);float ln=max(smoothstep(.5-.028*(1.+z*1.4),.5,e.x),smoothstep(.5-.03*(1.+z*1.4),.5,e.y))*exp(-z*.16);c=mix(uA*mix(.93,.45,dk),uC,ln*.9);c+=uB*.34*exp(-(w.y-h)*16.);}}
 else if(uM<6.5){c=mix(mix(uA,uB,.12),mix(uA,uC,.22),smoothstep(0.,.6,w.y));float m=length(w-vec2(.72,.17));c=mix(c,mix(hi,vec3(1),.6),smoothstep(.066,.062,m)*.92);c+=hi*.16*exp(-m*8.);for(int i=0;i<7;i++){float k=float(i),y=.33+.115*k+(.012+.006*k)*sin(w.x*(9.-k*.7)+t*(.35+.09*k)+k*2.1)+(.01+.004*k)*sin(w.x*(21.-k)-t*(.42+.05*k)+k),d=w.y-y;vec3 s=mix(mix(uC,uA,.45),mix(uB,uA,.12),k/6.);s=mix(s,s*.8,clamp(d*5.,0.,1.));s+=hi*.2*exp(-max(d,0.)*85.);c=mix(c,s,smoothstep(-.002,.002,d)*.94);}}
 else{c=mix(uA*mix(1.,.7,dk),mix(uA,uB,.3),w.y);for(int i=0;i<30;i++){float k=float(i),a=h1(vec2(k,1.)),b=h1(vec2(k,2.)),d=h1(vec2(k,5.));vec2 o=vec2(fract(a+.02*sin(t*(.12+a*.2)+k)+t*.004*(b-.5)),1.16-fract(b+t*(.012+.02*d))*1.24);float q=.012+.05*d*d,l=length(w-o);vec3 s=mix(uB,uC,step(.45,a));float in_=smoothstep(q,q*.86,l),g=.5+.5*sin(t*(.5+a)+k*2.);c=mix(c,mix(c,s,.5+.3*g),in_*(.3+.5*g));c+=(dk*.8+.1)*s*exp(-l*l/(q*q)*.4)*.3*g;}}
 o=vec4(clamp(c+(h1(p+t)-.5)*.012,0.,1.),1.);}`;
const NAMES=['uS','uB','uH','uF0','uF1'];
class Glass{
 constructor(cv,units,host){this.cv=cv;this.units=units;this.host=host;if(host){this.g=host.g;this.P=host.P;this.T={};this.blank=host.blank;return}const g=this.g=cv.getContext('webgl2',{alpha:false,antialias:false,powerPreference:'low-power'});if(!g)throw Error('no webgl2');
  this.P={};for(const k in FS)this.make(k,FS[k]);
  g.bindBuffer(g.ARRAY_BUFFER,g.createBuffer());g.bufferData(g.ARRAY_BUFFER,new Float32Array([0,0,1,0,0,1,1,1]),g.STATIC_DRAW);g.enableVertexAttribArray(0);g.vertexAttribPointer(0,2,g.FLOAT,false,0,0);g.enable(g.SCISSOR_TEST);g.enable(g.BLEND);g.blendFunc(g.ONE,g.ONE_MINUS_SRC_ALPHA);this.T={};this.blank=this.up(null,new Uint8Array([0,0,0,0]))}
 make(k,src){const g=this.g;const p=g.createProgram();for(const[t,s]of[[g.VERTEX_SHADER,VS],[g.FRAGMENT_SHADER,src]]){const h=g.createShader(t);g.shaderSource(h,s);g.compileShader(h);if(!g.getShaderParameter(h,g.COMPILE_STATUS))throw Error(k+': '+g.getShaderInfoLog(h));g.attachShader(p,h)}g.bindAttribLocation(p,0,'a');g.linkProgram(p);const u={};for(let i=0,n=g.getProgramParameter(p,g.ACTIVE_UNIFORMS);i<n;i++){const q=g.getActiveUniform(p,i);u[q.name.replace('[0]','')]=[g.getUniformLocation(p,q.name),q.type,q.size]}this.P[k]={p,u}}
 up(old,src,mip){const g=this.g,t=old||g.createTexture();g.bindTexture(g.TEXTURE_2D,t);if(src instanceof Uint8Array)g.texImage2D(g.TEXTURE_2D,0,g.RGBA,1,1,0,g.RGBA,g.UNSIGNED_BYTE,src);else{g.pixelStorei(g.UNPACK_PREMULTIPLY_ALPHA_WEBGL,true);g.texImage2D(g.TEXTURE_2D,0,g.RGBA,g.RGBA,g.UNSIGNED_BYTE,src);g.pixelStorei(g.UNPACK_PREMULTIPLY_ALPHA_WEBGL,false)}
  if(mip)g.generateMipmap(g.TEXTURE_2D);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_MIN_FILTER,mip?g.LINEAR_MIPMAP_LINEAR:g.LINEAR);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_MAG_FILTER,g.LINEAR);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_WRAP_S,g.CLAMP_TO_EDGE);g.texParameteri(g.TEXTURE_2D,g.TEXTURE_WRAP_T,g.CLAMP_TO_EDGE);return t}
 set(k,src,mip=true){this.T[k]=this.up(this.T[k],src,mip)}
 get(k){return this.T[k]||this.blank}
 fbo(w,h){const g=this.g,t=g.createTexture();g.bindTexture(g.TEXTURE_2D,t);g.texImage2D(g.TEXTURE_2D,0,g.RGBA8,w,h,0,g.RGBA,g.UNSIGNED_BYTE,null);for(const k of[g.TEXTURE_MIN_FILTER,g.TEXTURE_MAG_FILTER])g.texParameteri(g.TEXTURE_2D,k,g.LINEAR);for(const k of[g.TEXTURE_WRAP_S,g.TEXTURE_WRAP_T])g.texParameteri(g.TEXTURE_2D,k,g.CLAMP_TO_EDGE);const f=g.createFramebuffer();g.bindFramebuffer(g.FRAMEBUFFER,f);g.framebufferTexture2D(g.FRAMEBUFFER,g.COLOR_ATTACHMENT0,g.TEXTURE_2D,t,0);return{f,t,w,h}}
 size(w,h){if(this.W===w&&this.H===h)return;const g=this.g;if(this.q){g.deleteSync(this.q);this.q=null}this.W=w;this.H=h;this.szAt=performance.now();this.raw=true;if(!this.host){if(this.cv.width!==w)this.cv.width=w;if(this.cv.height!==h)this.cv.height=h}this.u=w/this.units;(this.F||[]).forEach(b=>{g.deleteTexture(b.t);g.deleteFramebuffer(b.f)});const d=n=>[Math.max(2,w>>n),Math.max(2,h>>n)];this.F=[this.fbo(w,h),this.fbo(w,h),this.fbo(...d(1)),this.fbo(...d(2)),this.fbo(...d(3)),this.fbo(...d(4)),this.fbo(...d(2)),this.fbo(...d(3)),this.fbo(...d(4)),this.fbo(w,h)];this.bk='';this.dl=[]}
 free(){const g=this.g;(this.F||[]).forEach(b=>{g.deleteTexture(b.t);g.deleteFramebuffer(b.f)});this.F=null;this.W=this.H=0;this.bk=''}
 del(k){if(this.T[k]){this.g.deleteTexture(this.T[k]);delete this.T[k]}}
 blit(a,b,r){const g=this.g;r=r||[0,0,this.W,this.H];g.bindFramebuffer(g.READ_FRAMEBUFFER,a.f);g.bindFramebuffer(g.DRAW_FRAMEBUFFER,b?b.f:null);g.scissor(0,0,b?b.w:this.W,b?b.h:this.H);g.blitFramebuffer(...r,...r,g.COLOR_BUFFER_BIT,g.NEAREST)}
 // draw the still part once and keep it, with its soft copies when glass needs them
 base(key,glass,fn){const F=this.F;if(this.bk!==key){this.to(F[0]);fn();if(glass)this.snap();this.blit(F[0],F[9]);this.bk=key;this.dl=[];this.full=(this.full||0)+1}else{this.blit(F[9],F[0]);if(glass)for(const r of this.dl)this.blit(F[9],F[1],r);this.dl=[]}this.to(F[0])}
 // refresh only the area around one small thing
 near(x,y,w,h){const u=this.u,L=Math.max(0,Math.floor((x-w)*u)),R=Math.min(this.W,Math.ceil((x+w)*u)),T=Math.max(0,Math.floor((y-h)*u)),B=Math.min(this.H,Math.ceil((y+h)*u));if(R<=L||B<=T)return;const r=[L,this.H-B,R,this.H-T];this.blit(this.F[0],this.F[1],r);this.dl.push(r);this.to(this.F[0])}
 to(b){const g=this.g;g.bindFramebuffer(g.FRAMEBUFFER,b?b.f:null);g.viewport(0,0,b?b.w:this.W,b?b.h:this.H);this.tw=b?b.w:this.W;this.th=b?b.h:this.H;g.scissor(0,0,this.tw,this.th)}
 draw(k,box,U){const g=this.g,{p,u}=this.P[k];g.useProgram(p);let n=0;const put=(name,v)=>{const q=u[name];if(!q)return;const[l,t,z]=q;if(z>1)t===g.FLOAT?g.uniform1fv(l,v):g.uniform4fv(l,v);else if(t===g.INT)g.uniform1i(l,v);else if(t===g.SAMPLER_2D){g.activeTexture(g.TEXTURE0+n);g.bindTexture(g.TEXTURE_2D,v||this.blank);g.uniform1i(l,n++)}else if(t===g.FLOAT)g.uniform1f(l,v);else if(t===g.FLOAT_VEC2)g.uniform2f(l,v[0],v[1]);else if(t===g.FLOAT_VEC3)g.uniform3f(l,v[0],v[1],v[2]);else if(t===g.FLOAT_VEC4)g.uniform4f(l,v[0],v[1],v[2],v[3]);else g.uniformMatrix3fv(l,false,v)};
  put('uBox',box);put('uRes',[this.tw,this.th]);for(const i in U)put(i,U[i]);g.drawArrays(g.TRIANGLE_STRIP,0,4)}
 // take a picture of everything drawn so far, sharp plus two softer copies, for the next layer of glass to look through
 snap(){const g=this.g,F=this.F;g.disable(g.BLEND);const go=(k,s,d)=>{this.to(d);this.draw(k,[0,0,d.w,d.h],{uT:s.t,uPx:[(k==='up'?.5:1)/s.w,(k==='up'?.5:1)/s.h]})};
  this.blit(F[0],F[1]);go('down',F[1],F[2]);go('down',F[2],F[3]);go('down',F[3],F[4]);go('up',F[4],F[6]);go('down',F[4],F[5]);go('down',F[5],F[8]);go('up',F[8],F[7]);g.enable(g.BLEND);this.to(F[0])}
 begin(){this.bk='';this.to(this.F[0])}
 // a guest draws with its host's surface: its picture is shown there for a moment, copied out, and the host's own picture put back before anyone sees
 peek(x,w,h){const H=this.host,g=this.g;if(!H.F||!this.F)return;const k=Math.min(1,H.W/this.W,H.H/this.H),W=Math.floor(this.W*k),V=Math.floor(this.H*k);g.disable(g.BLEND);g.bindFramebuffer(g.FRAMEBUFFER,null);g.viewport(0,0,W,V);g.scissor(0,0,W,V);this.tw=W;this.th=V;this.draw('copy',[0,0,W,V],{uT:this.F[0].t});g.enable(g.BLEND);
  // some devices hand over an empty picture here. That is noticed by asking the chip itself, and from then on the picture is fetched the longer way
  if(!Glass.slowPeek){x.drawImage(H.cv,0,H.H-V,W,V,0,0,w,h);if((this.pk=(this.pk|0)+1)<7||this.pk%90===0||Glass.testBlank){try{const p=Glass.probe||(Glass.probe=Object.assign(document.createElement('canvas'),{width:8,height:8}).getContext('2d',{willReadFrequently:true})),e=new Uint8Array(4);p.clearRect(0,0,8,8);p.drawImage(x.canvas,0,0,w,h,0,0,8,8);const d=p.getImageData(0,0,8,8).data;let m=0,n=0;for(let i=0;i<64;i++)m+=d[i*4]+d[i*4+1]+d[i*4+2];for(const[a,b]of[[.5,.5],[.2,.3],[.8,.3],[.3,.8],[.7,.75],[.1,.95]]){g.readPixels(Math.floor(W*a),Math.floor(V*b),1,1,g.RGBA,g.UNSIGNED_BYTE,e);n+=e[0]+e[1]+e[2]}if(Glass.testBlank||m<64&&n>120){Glass.slowPeek=1;if(this.onslow)this.onslow()}}catch(z){}}}
  if(Glass.slowPeek){const n=W*V*4;if(!this.rb||this.rb.length!==n){this.rb=new Uint8Array(n);this.rc=document.createElement('canvas');this.rc.width=W;this.rc.height=V}g.readPixels(0,0,W,V,g.RGBA,g.UNSIGNED_BYTE,this.rb);const c=this.rc.getContext('2d'),I=c.createImageData(W,V),o=I.data,r=W*4;for(let y=0;y<V;y++)o.set(this.rb.subarray((V-1-y)*r,(V-y)*r),y*r);for(let i=3;i<n;i+=4)o[i]=255;c.putImageData(I,0,0);x.drawImage(this.rc,0,0,w,h)}
  H.end()}
 // Some web views let one window's clip area leak onto another window's surface, which leaves part of the picture black.
 // So now and then: paint the whole surface almost black, ask for its corners, and put the picture straight back. The answer is picked up on a later call, so nothing ever waits for it.
 // Gives 1 when a cut-off surface was found and made anew, -1 when that keeps happening
 inspect(){if(Glass.deaf||this.raw)return 0;const g=this.g,W=this.W,H=this.H,q=this.q;let r=0,young=false;if(q){if(g.clientWaitSync(q,0,0)===g.TIMEOUT_EXPIRED)return 0;g.deleteSync(q);this.q=null;this.seen=(this.seen||0)+1;const p=new Uint8Array(32);g.bindBuffer(g.PIXEL_PACK_BUFFER,this.pk);g.getBufferSubData(g.PIXEL_PACK_BUFFER,0,p);g.bindBuffer(g.PIXEL_PACK_BUFFER,null);
   if([0,4,8,12].every(i=>p[i]<9&&p[i+1]>9&&p[i+1]<15&&p[i+2]>15&&p[i+2]<22)){Glass.sane=true;const whole=[19,23,27,31].every(i=>p[i]>200);if(whole||this.odd>5){this.cuts=0;if(whole)this.odd=0}else{this.odd=(this.odd||0)+1;this.bk='';r=1;young=performance.now()-(this.szAt||0)<3000 /* just resized: not drawn yet is normal */}}else if(++Glass.asked>3&&!Glass.sane||(this.cuts||0)>=2){Glass.deaf=true;r=-1}else{this.bk='';this.cuts=(this.cuts||0)+1;this.cv.width=W+2;this.cv.height=H+2;this.cv.width=W;this.cv.height=H;r=1}if(r<0)return r}
  if(!this.pk){this.pk=g.createBuffer();g.bindBuffer(g.PIXEL_PACK_BUFFER,this.pk);g.bufferData(g.PIXEL_PACK_BUFFER,32,g.STREAM_READ)}else g.bindBuffer(g.PIXEL_PACK_BUFFER,this.pk);
  this.to(null);g.clearColor(0,0,0,1);g.clear(g.COLOR_BUFFER_BIT);this.draw('img',[0,0,W,H],{uT:this.blank,uUV:[0,0,1,1],uCol:[6/255,12/255,18/255,1],uFlat:1,uR:0,uA:1,uClip:[-1e4,1e4]});
  [[1,1],[W-2,1],[1,H-2],[W-2,H-2]].forEach(([x,y],i)=>g.readPixels(x,y,1,1,g.RGBA,g.UNSIGNED_BYTE,i*4));
  // and the picture it is copied from: wherever that was never drawn, it is still see-through
  g.bindFramebuffer(g.FRAMEBUFFER,this.F[0].f);[[1,1],[W-2,1],[1,H-2],[W-2,H-2]].forEach(([x,y],i)=>g.readPixels(x,y,1,1,g.RGBA,g.UNSIGNED_BYTE,16+i*4));g.bindBuffer(g.PIXEL_PACK_BUFFER,null);this.q=g.fenceSync(g.SYNC_GPU_COMMANDS_COMPLETE,0);this.end();g.flush();if(r&&!young)this.mend=performance.now();return r}
 end(){this.raw=false;if(this.host)return;const g=this.g;g.disable(g.BLEND);this.to(null);this.draw('copy',[0,0,this.W,this.H],{uT:this.F[0].t});g.enable(g.BLEND);if(this.done)g.deleteSync(this.done);this.done=g.fenceSync(g.SYNC_GPU_COMMANDS_COMPLETE,0);this.at=performance.now();this.n=(this.n||0)+1;g.flush()}
 // is the graphics chip still working on the last picture? Then a new one can wait, so pictures never pile up while a game keeps the chip busy. Never longer than a second
 busy(){const g=this.g;if(!this.done||this.host||g.isContextLost())return false;if(performance.now()-this.at<1000&&g.clientWaitSync(this.done,0,0)===g.TIMEOUT_EXPIRED)return true;g.deleteSync(this.done);this.done=null;return false}
 img(t,x,y,w,h,r=0,a=1,o={}){const u=this.u;this.draw('img',[x*u,y*u,w*u,h*u],{uT:t,uUV:o.uv||[0,0,1,1],uCol:o.col||[0,0,0,0],uFlat:o.col?1:0,uR:r*u,uA:a,uClip:[-1e4,1e4]})}
 // the same with four corners, clockwise from the top left. They may be anywhere, so it can lean back
 quad(t,c,o={}){const u=this.u,[a,b,d,e]=c.map(p=>[p[0]*u,p[1]*u]),x=c.map(p=>p[0]*u),y=c.map(p=>p[1]*u),X=Math.min(...x)-2,Y=Math.min(...y)-2,W=Math.max(...x)+2-X,H=Math.max(...y)+2-Y;if(W<4||H<4)return;
  const sx=a[0]-b[0]+d[0]-e[0],sy=a[1]-b[1]+d[1]-e[1],p=b[0]-d[0],q=e[0]-d[0],r=b[1]-d[1],s=e[1]-d[1],D=p*s-q*r;if(Math.abs(D)<1e-3)return;const g=(sx*s-q*sy)/D,h=(p*sy-sx*r)/D,
  A=b[0]-a[0]+g*b[0],B=e[0]-a[0]+h*e[0],C=a[0],E=b[1]-a[1]+g*b[1],F=e[1]-a[1]+h*e[1],G=a[1],m=[F-G*h,C*h-B,B*G-C*F,G*g-E,A-C*g,C*E-A*G,E*h-F*g,B*g-A*h,A*F-B*E],k=1/(m[8]||1e-9);
  this.draw('tilt',[X,Y,W,H],{uT:t,uM:[m[0]*k,m[3]*k,m[6]*k,m[1]*k,m[4]*k,m[7]*k,m[2]*k,m[5]*k,m[8]*k],uA:o.a??1,uDim:o.dim??1,uFade:o.fade||0,uAr:o.ar||1,uRr:o.r||0})}
 // a hand-drawn picture around its middle
 hand(t,x,y,w,h,o={}){const u=this.u,m=(w+h)*.12+2;this.draw('hand',[(x-w-m)*u,(y-h-m)*u,(w+m)*2*u,(h+m)*2*u],{uT:t,uA:o.a??1,uRot:o.rot||0,uRev:o.rev??1,uC:[x*u,y*u],uS2:[w*u,h*u]})}
 // strokes: [x0,y0,x1,y1,radius]
 ink(S,col,line,o={}){const u=this.u,m=(o.k||6)*.5+4,a=new Float32Array(80),b=new Float32Array(20);let L=1e4,R=-1e4,T=1e4,B=-1e4;const n=Math.min(20,S.length);for(let i=0;i<n;i++){const s=S[i];a.set([s[0]*u,s[1]*u,s[2]*u,s[3]*u],i*4);b[i]=s[4]*u;L=Math.min(L,s[0]-s[4],s[2]-s[4]);R=Math.max(R,s[0]+s[4],s[2]+s[4]);T=Math.min(T,s[1]-s[4],s[3]-s[4]);B=Math.max(B,s[1]+s[4],s[3]+s[4])}
  const r=o.rect;if(r){L=Math.min(L,r[0]-r[2]);R=Math.max(R,r[0]+r[2]);T=Math.min(T,r[1]-r[3]);B=Math.max(B,r[1]+r[3])}L=Math.max((L-m)*u,0);T=Math.max((T-m)*u,0);R=Math.min((R+m)*u,this.W);B=Math.min((B+m)*u,this.H);if(R<=L||B<=T)return;
  this.draw('ink',[L,T,R-L,B-T],{uS4:a,uW:b,uN:n,uR:r?r.slice(0,4).map(v=>v*u):[0,0,0,0],uRad:r?(r[4]||0)*u:0,uCol:col,uLine:line,uK:(o.k||6)*u,uRough:(o.rough??.8)*u,uSeed:o.seed||1,uPx:u,uLw:(o.lw??1.1)*u,uOff:[(o.off??1.6)*u,(o.off??1.6)*u]})}
 // one picture of a live wallpaper into texture k. V: which part of the scene this screen shows
 live(k,m,t,cs,V,w,h){const g=this.g;if(this.P.live===undefined)try{this.make('live',LIVE_FS)}catch(e){this.P.live=null;console.warn('live '+e.message)}if(!this.P.live)return false;const L=this.LV||(this.LV={});let f=L[k];if(!f||f.w!==w||f.h!==h||f.g!==g){if(f&&f.g===g){g.deleteTexture(f.t);g.deleteFramebuffer(f.f)}f=L[k]=this.fbo(w,h);f.g=g}g.disable(g.BLEND);this.to(f);this.draw('live',[0,0,w,h],{uT:t,uM:m,uV:V,uA:cs[0],uB:cs[1],uC:cs[2]});g.enable(g.BLEND);this.T[k]=f.t;return true}
 // the same as a small picture, for the gallery and to tell light from dark
 shot(m,t,cs,V,w,h){if(!this.live('shot',m,t,cs,V,w,h))return null;const g=this.g,f=this.LV.shot,p=new Uint8ClampedArray(w*h*4);g.bindFramebuffer(g.FRAMEBUFFER,f.f);g.readPixels(0,0,w,h,g.RGBA,g.UNSIGNED_BYTE,p);const c=document.createElement('canvas');c.width=w;c.height=h;c.getContext('2d').putImageData(new ImageData(p,w,h),0,0);return c}
 soft(c,x,y,w,h,add){const u=this.u;this.draw(add?'add':'soft',[(x-w)*u,(y-h)*u,w*2*u,h*2*u],{uCol:c})}
 // x, y are the middle, w and h are half sizes, all in screen units
 pane(x,y,w,h,r,o={}){const u=this.u,F=this.F,m=24*u,b=o.b;let L=x-w,R=x+w,T=y-h,B=y+h;if(b){L=Math.min(L,b[0]-b[2]);R=Math.max(R,b[0]+b[2]);T=Math.min(T,b[1]-b[3]);B=Math.max(B,b[1]+b[3])}
  L=Math.max(L*u-m,0);T=Math.max(T*u-m,0);R=Math.min(R*u+m,this.W);B=Math.min(B*u+m,this.H);if(R<=L||B<=T)return;const G=this.look;
  this.draw('glass',[L,T,R-L,B-T],{uS:F[1].t,uB:F[6].t,uH:F[7].t,uR:[x*u,y*u,w*u,h*u],uRad:r*u,uR2:b?[b[0]*u,b[1]*u,b[2]*u,b[3]*u]:[0,0,0,0],uRad2:b?b[4]*u:1,uK:(o.k||8)*u,uBez:Math.min(o.bez||8,Math.min(w,h))*u,uIor:(o.ior??12)*G.depth*u,uBlur:Math.min(1,(o.blur||0)*G.frost*2),uDisp:(o.disp??1)*G.rainbow,uAlpha:o.a??1,uShadow:(o.sh??.3),uMag:o.mag||1,uCorner:o.corner||0,uPx:u,uFlip:o.flip||1,uAcc:G.acc,uL:G.light,uTint:o.tint||G.tint,uTint2:o.tint2||o.tint||G.tint,uClip:[-1e4,1e4]})}
}
// deaf: this graphics chip does not give the test color back the way it should, so its answers mean nothing and are no longer asked for
Glass.deaf=false;Glass.sane=false;Glass.asked=0;
