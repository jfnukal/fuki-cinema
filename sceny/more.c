#include "spol.h"
/* Mesicni more. Vsechny vlny maji cely pocet period za smycku, proto navazuje beze svu. */
#define M 44
static f kx[M],kz[M],am[M],ph[M],om[M]; static int hot;static const f T=20;
static v3 mes;
static void pripravit(f t){ if(!hot){hot=1;for(int i=0;i<M;i++){f l=34*powf(.872f,i);f k=PI2/l;f a=(rnd(i,1,9)-.5f)*(1.0f+1.6f*i/M)+1.45f;kx[i]=k*cosf(a);kz[i]=k*sinf(a);
   am[i]=.0105f*powf(l,1.02f)*(i<4?.55f:1);ph[i]=PI2*rnd(i,2,9);f n=roundf(sqrtf(9.81f*k)*.62f*T/PI2);om[i]=PI2*(n<1?1:n);} mes=nor(V(.17f,.205f,1));}
 static f f0[M];(void)f0; static f z0;(void)z0; }
static inline f vys(f x,f z,f t,int m){f h=0;
 #pragma GCC ivdep
 for(int i=0;i<m;i++){f p=kx[i]*x+kz[i]*z+ph[i]-om[i]*t;f s=.5f+.5f*sinf(p);h+=am[i]*(s*s*1.5f-.5f);}return h;}
static v3 obloha(v3 d,f t,int hv){f y=d.y<0?0:d.y;v3 c=mixv(V(.0105f,.0200f,.036f),V(.0012f,.0030f,.0085f),powf(cl(y*2.3f,0,1),.55f));
 f m=dot(d,mes);f ang=acosf(cl(m,-1,1));
 c=add(c,mul(V(.55f,.66f,.85f),.19f*expf(-ang*11)*.8f+.022f*expf(-ang*2.6f)));
 /* mraky */
 f u=d.x/(y+.13f),v=1/(y+.13f);f a=PI2*t;f n=fbm3(u*.55f+.10f*cosf(a)+7,v*.62f+.10f*sinf(a),.5f+.25f*sinf(a),hv?6:3,5);
 f mr=ss(.36f,.62f,n)*ss(.0f,.06f,y);
 if(hv){f r=.026f;f di=ss(r,r*.955f,ang);if(di>0){v3 q=V((d.x/d.z-mes.x/mes.z)/r,(d.y/d.z-mes.y/mes.z)/r,0);f sk=.80f+.35f*(fbm3(q.x*1.7f+3,q.y*1.7f,.3f,5,77)-.5f)*2;c=add(c,mul(V(1.0f,.96f,.87f),di*.62f*sk*sk*(1-.75f*mr)));}
  /* hvezdy */
  f sx=d.x/d.z*260,sy=d.y/d.z*260;int i=(int)floorf(sx),j=(int)floorf(sy);f h=rnd(i,j,3);if(h>.965f){f dx=sx-i-.2f-.6f*rnd(i,j,4),dy=sy-j-.2f-.6f*rnd(i,j,5);f b=expf(-(dx*dx+dy*dy)*90)*(h-.965f)*34*(.7f+.3f*sinf(PI2*(t*(3+(int)(h*9e3)%5)+h*40)));c=add(c,mul(V(.7f,.8f,1),b*.55f*(1-mr)*ss(.02f,.2f,y)));}}
 v3 mc=add(V(.0028f,.0046f,.0080f),mul(V(.36f,.42f,.52f),(.16f*expf(-ang*4.2f)+.22f*expf(-ang*14))*(1.25f-mr)));
 return mixv(c,mc,mr*.82f);}
static void sloupec(int y,f*r,f t){f ar=W/(f)H;f cy=3.7f+.16f*sinf(PI2*t);f nk=-.035f+.004f*sinf(PI2*t+1);
 for(int x=0;x<W;x++){f sx=((x+.5f)/W*2-1)*ar*.46f,sy=(1-(y+.5f)/H*2)*.46f+.035f;v3 d=nor(V(sx,sy+nk,1));v3 c;
  if(d.y>-.0012f)c=obloha(d,t,1);
  else{f t0=(cy-1.1f)/-d.y,t1=(cy+1.1f)/-d.y;f a=t0,ha=1,b=t1;f px=0,pz=0;int mm=t0>160?14:t0>60?22:30;
   f hb=-1;for(int i=0;i<11;i++){f tm=mix(a,b,cl(ha/(ha-hb+1e-6f),.04f,.96f));px=d.x*tm;pz=d.z*tm;f hm=cy+d.y*tm-vys(px,pz,t,mm);if(hm<0){b=tm;hb=hm;}else{a=tm;ha=hm;}}
   f s=mix(a,b,.5f);px=d.x*s;pz=d.z*s;f e=.006f+s*.0011f;int mn=s>220?24:s>90?34:M;f h0=vys(px,pz,t,mn),hx=vys(px+e,pz,t,mn),hz=vys(px,pz+e,t,mn);
   f ut=1/(1+s*.0042f);v3 n=nor(V(-(hx-h0)/e*ut,1,-(hz-h0)/e*ut));
   f nd=-dot(n,d);if(nd<.02f)nd=.02f;f fr=.02f+.98f*powf(1-nd,5);v3 rf=add(d,mul(n,2*nd));if(rf.y<0)rf.y=-rf.y*.4f;rf=nor(rf);
   v3 ob=obloha(rf,t,0);v3 vo=add(V(.0007f,.0027f,.0042f),mul(V(.0028f,.0125f,.0155f),cl((h0+.5f)*.55f,0,1)*.55f));
   c=mixv(vo,ob,fr);
   f lesk=1-dot(rf,mes);f dr=.0011f+.0105f*cl(s/420,0,1);f sp=expf(-lesk/dr)*(.0021f/dr);c=add(c,mul(V(1,.93f,.80f),sp*fr*9));
   f ml=1-expf(-s*s*1.1e-6f);c=mixv(c,obloha(nor(V(d.x,.004f,d.z)),t,0),ml);}
  f vx=(x+.5f)/W*2-1,vy=(y+.5f)/H*2-1;f vg=1-.30f*(vx*vx*.8f+vy*vy*.7f);
  r[x*3]=c.x*vg;r[x*3+1]=c.y*vg;r[x*3+2]=c.z*vg;}}
