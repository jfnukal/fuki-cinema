#include "spol.h"
/* Prazdny kinosal. Platno sviti do salu, od promitacky pod stropem k nemu jde kuzel svetla s prachem. Sedadla jsou obrysy proti platnu.
   Promitacka visi pred divakem tesne nad hornim okrajem obrazu: kuzel je u ni uzky a k platnu se rozsiruje. Kdyz byla za zady,
   byl divak skoro uvnitr kuzele a ten vypadal jako mlha pres cely strop. */
static const f ZP=24,XP=8.2f,Y0=-.2f,Y1=6.7f; static v3 PR={0,8.3f,8.8f};
static f bar[3],A;
static v3 film(f u,f v,f t){ /* abstraktni svetlo na platne, u -1..1 v 0..1 */
 f a=PI2*t;f n=fbm3(u*1.1f+.45f*cosf(a),v*.9f+.45f*sinf(a)+3,1.5f+.5f*sinf(a),4,21);f m=fbm3(u*.7f-.4f*sinf(a)+9,v*1.2f+.4f*cosf(a),2.5f+.5f*cosf(a),4,33);
 f h=ss(.18f,.62f,n);v3 c=mixv(V(.035f,.14f,.24f),V(1.0f,.50f,.17f),h);c=mixv(c,V(1.05f,.86f,.62f),ss(.42f,.66f,m)*h*.8f);c=mul(c,.16f+.50f*ss(.15f,.65f,m));
 return c;}
static v3 prum,sloup[64];
static void pripravit(f t){A=PI2*t;prum=V(0,0,0);for(int i=0;i<64;i++){sloup[i]=V(0,0,0);for(int j=0;j<8;j++)sloup[i]=add(sloup[i],mul(film((i+.5f)/32-1,(j+.5f)/8,t),.125f));prum=add(prum,mul(sloup[i],1/64.f));}}
#define PRACH 1400
static f prx[PRACH],pry[PRACH],prb[PRACH],prr[PRACH];static int prh=-1;
static pthread_mutex_t zp=PTHREAD_MUTEX_INITIALIZER;
static f FO=1.62f,CY=3.35f,SK=-.015f;
static int vkuzelu(v3 p,f*u,f*v){f s=(p.z-PR.z)/(ZP-PR.z);if(s<.02f||s>1)return 0;*u=(p.x-PR.x*(1-s))/(XP*s);f yd=mix(PR.y,Y0,s),yh=mix(PR.y,Y1,s);*v=(p.y-yd)/(yh-yd);return fabsf(*u)<1&&*v>0&&*v<1;}
static void prach(f t){pthread_mutex_lock(&zp);if(prh!=cur){f ar=W/(f)H;for(int i=0;i<PRACH;i++){/* prach jen tam, kde ho kuzel osviti: nahodne misto v kuzelu a kousek kolem, at se do nej a z nej vznasi */
  f sk=.05f+.93f*powf(rnd(i,1,50),.8f);f z=PR.z+sk*(ZP-PR.z);f n=1+(int)(rnd(i,2,50)*2);
  f x=(rnd(i,3,50)*2-1)*XP*sk*1.12f+.25f*sinf(A*n+i),y=mix(mix(PR.y,Y0,sk),mix(PR.y,Y1,sk),rnd(i,4,50)*1.16f-.08f)+.18f*cosf(A*n+i*1.7f);f fz=rnd(i,5,50);f zz=z+.3f*sinf(A+i);
  prx[i]=(x/zz*FO/ar*.5f+.5f)*W;pry[i]=(.5f-((y-CY)/zz+SK)*FO*.5f)*H;f u,v;int k=vkuzelu(V(x,y,zz),&u,&v);f bl=.5f+.5f*sinf(A*(1+(int)(fz*3))+fz*60);
  prb[i]=k?(.25f+.75f*bl*bl)*(.4f+1.2f*rnd(i,6,50)):0;prr[i]=(.9f+13.f/zz*(.3f+rnd(i,7,50)))*H/1080.f;}prh=cur;}pthread_mutex_unlock(&zp);}
static void sloupec(int y,f*r,f t){prach(t);f ar=W/(f)H;f sy=((1-(y+.5f)/H*2))/FO-SK;
 for(int x=0;x<W;x++){f sx=((x+.5f)/W*2-1)*ar/FO;v3 d=V(sx,sy,1);v3 c=V(0,0,0);f zh=ZP;int kryto=0;
  /* sedadla: rady od nejblizsi, stupnovite klesaji */
  for(int i=0;i<9&&!kryto;i++){f z=2.6f+i*1.75f;f px=sx*z,py=CY+sy*z;f vrch=1.52f-i*.235f;f po=(i&1)?.5f:0;f sir=1.18f;f q=px/sir+po;f id=floorf(q);f u=(q-id-.5f)*sir;f ul=fabsf(px)-.62f;if(fabsf(px)>9.4f-i*.05f)continue;
   f hw=.50f,rr=.23f;f dy=py-(vrch-rr),dx=fabsf(u)-(hw-rr);f D=dx>0&&dy>0?sqrtf(dx*dx+dy*dy)-rr:(dx>dy?dx:dy)-rr;f op=py-(vrch-.62f);f D2=fabsf(fabsf(u)-sir*.5f)-.055f;if(op>0)D2=D2>op?D2:op;D=D<D2?D:D2;f px1=z/(H*FO*.5f);
   if(D<px1){f kr=cl(.5f-D/px1,0,1);/* hrana osvetlena platnem */
     f hr=expf(D*(26+i))*ss(vrch-.9f,vrch,py);int ii=(int)cl((px/ z*ZP/XP*.5f+.5f)*64,0,63);v3 sv=mixv(prum,sloup[ii],.55f);f vz=1/(1+.018f*(ZP-z)*(ZP-z)*.35f);
     v3 s=add(mul(V(.0040f,.0018f,.0022f),1),mul(mulv(sv,V(1,.62f,.55f)),hr*.85f*vz));
     s=add(s,mul(V(.011f,.0016f,.0024f),ss(vrch-1.1f,vrch-.1f,py)*(.6f+.4f*cosf(u*5))*(.5f+.5f*vz)));
     if(kr>.98f){c=s;kryto=1;zh=z;}else{c=mixv(c,s,kr);}}}
  if(!kryto){v3 p=add(V(0,CY,0),mul(d,ZP));f yy=p.y,xx=p.x;v3 b;f sw=10.4f;
   if(fabsf(xx)<=sw&&yy<8.9f&&yy>-2.9f){ /* celni stena */
    f dx=fabsf(xx)-XP,dy=fabsf(yy-(Y0+Y1)*.5f)-(Y1-Y0)*.5f;f D=dx>dy?dx:dy;v3 plt=film(xx/XP,(yy-Y0)/(Y1-Y0),t);f vg=1-.22f*(xx/XP)*(xx/XP);plt=mul(plt,.95f*vg);
    f fo=.5f+.5f*cosf(xx*9.5f+.6f*sinf(yy*.4f+xx));v3 zav=mulv(V(.10f,.010f,.016f),add(mul(prum,2.4f),V(.02f,.014f,.014f)));zav=mul(zav,(.12f+.88f*fo*fo)*expf(-D*.55f));v3 ram=V(.0012f,.0012f,.0014f);
    f e=cl(.5f-D/.02f,0,1);b=D<.16f?ram:zav;b=mixv(b,plt,e);b=add(b,mul(prum,.05f*expf(-fabsf(D)*1.6f)*(1-e)));
   }else{ /* bocni steny, strop, podlaha */
    f tw=sw/fabsf(sx+1e-6f),tc=sy>0?(8.9f-CY)/sy:1e9f,tf=sy<0?(CY+2.9f)/-sy:1e9f;f k=tw<tc?(tw<tf?tw:tf):(tc<tf?tc:tf);if(k>ZP)k=ZP;v3 q=add(V(0,CY,0),mul(d,k));zh=k;f dz=ZP-q.z;v3 sv=mul(prum,3.4f/(1+.030f*dz*dz));
    if(k==tw){f fo=.5f+.5f*cosf(q.z*5.2f);b=mulv(V(.085f,.020f,.024f),sv);b=mul(b,.2f+.8f*fo);
      f lz=q.z-floorf(q.z/5.2f)*5.2f-2.6f,ly=q.y-4.3f;f g=expf(-(lz*lz*1.1f+(ly>0?ly*ly*.16f:ly*ly*.55f)));f jm=expf(-(lz*lz*60+ly*ly*9));b=add(b,mul(V(1,.46f,.15f),g*.011f+jm*.30f));
    }else if(k==tc){f px=q.x-floorf(q.x/2.6f)*2.6f-1.3f;f hr=ss(.0f,.06f,fabsf(fabsf(px)-1.22f));b=mul(mulv(V(.045f,.036f,.036f),sv),.45f+.55f*hr);}
    else b=mulv(V(.03f,.012f,.014f),sv);}
   c=add(c,b);}
  /* promitacka pod stropem: tmave telo a svitici objektiv, ze ktereho kuzel vychazi */
  if(zh>PR.z){f lx=sx*PR.z-PR.x,ly=CY+sy*PR.z-PR.y;f bx=fabsf(lx)-.46f,by=fabsf(ly-.36f)-.34f;f D=bx>by?bx:by;f zv=fabsf(lx)-.05f;
   f kr=ss(.012f,-.012f,D);if(ly>.7f&&zv<0)kr=1;c=mixv(c,add(V(.0020f,.0018f,.0020f),mul(prum,.010f*ss(-.05f,-.30f,ly-.36f))),kr);
   f r2=lx*lx+ly*ly;c=add(c,mul(V(1,.90f,.72f),2.2f*expf(-r2/.0030f)+.16f*expf(-r2/.045f)+.022f*expf(-r2/.9f)));}
  /* paprsek */
  {v3 ac=V(0,0,0);f jt=rnd(x,y,cur*0+7);int K=22;
   /* kuzel je ctyri roviny pres vrchol, kazda dava podminku a*z+b>0: z nich vyjde usek [za,zb], kde paprsek pohledu kuzelem jde */
   f L=ZP-PR.z,za=PR.z+.02f*L,zb=zh;f ka[4],kb[4];
   ka[0]=XP/L-sx;kb[0]=-XP*PR.z/L-PR.x;ka[1]=XP/L+sx;kb[1]=-XP*PR.z/L+PR.x;
   ka[2]=sy-(Y0-PR.y)/L;kb[2]=CY-PR.y+(Y0-PR.y)*PR.z/L;ka[3]=(Y1-PR.y)/L-sy;kb[3]=PR.y-CY-(Y1-PR.y)*PR.z/L;
   for(int j=0;j<4;j++){if(fabsf(ka[j])<1e-7f){if(kb[j]<=0)zb=-1;}else{f z0=-kb[j]/ka[j];if(ka[j]>0){if(z0>za)za=z0;}else if(z0<zb)zb=z0;}}
   f st=(zb-za)/K;if(zb>za)for(int i=0;i<K;i++){f z=za+(i+jt)*st;v3 p=V(sx*z,CY+sy*z,z);f u,v;if(vkuzelu(p,&u,&v)){f pr=(u*.5f+.5f)*64;int k=(int)cl(pr,0,62);v3 l=mixv(sloup[k],sloup[k+1],cl(pr-k,0,1));l=mixv(l,film(u,v,t),.0f);f s=(z-PR.z)/(ZP-PR.z);
    f e=ss(0,.14f,1-fabsf(u))*ss(0,.18f,v)*ss(0,.18f,1-v);f hu=.55f+.9f*sum3(p.x*.9f+.5f*cosf(A),p.y*.9f+.5f*sinf(A),p.z*.35f,91);
    f pruh=.45f+1.1f*sum2(u*9+.6f*cosf(A),v*3.f+.6f*sinf(A),17);ac=add(ac,mul(l,e*hu*pruh*st*.034f/(s*s+.22f)));}}
   c=add(c,mulv(ac,V(1,.95f,.9f)));}
  f vx=(x+.5f)/W*2-1,vy=(y+.5f)/H*2-1;f vg=1-.35f*(vx*vx*.7f+vy*vy*.6f);r[x*3]=c.x*vg;r[x*3+1]=c.y*vg;r[x*3+2]=c.z*vg;}
 for(int i=0;i<PRACH;i++)if(prb[i]>0){f R=prr[i];f dy=y+.5f-pry[i];if(fabsf(dy)>R*2.2f)continue;int a=(int)(prx[i]-R*2.2f),b=(int)(prx[i]+R*2.2f);if(a<0)a=0;if(b>=W)b=W-1;f in=prb[i]*.16f/(1+R*R*.05f*(1080.f/H)*(1080.f/H));for(int x=a;x<=b;x++){f dx=x+.5f-prx[i];f g=expf(-(dx*dx+dy*dy)/(R*R)*1.6f)*in;r[x*3]+=g*(prum.x*.7f+.35f);r[x*3+1]+=g*(prum.y*.7f+.27f);r[x*3+2]+=g*(prum.z*.7f+.18f);}}}
