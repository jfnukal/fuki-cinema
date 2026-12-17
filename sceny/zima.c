/* Zasnezena chalupa se svetylky, v noci snezi. Kazda vlocka i blikani ma za smycku cely pocet opakovani. */
#define K 5
#define VZORKU 4
#include "vrstvy.h"
enum{SNIH=1,ZED,STRECHA,DREVO,OKNO,JEHLICI,KOMIN,DVERE,CIHLA,MRKEV,UHEL,SALA};
typedef struct{v3 p;int g;}Zar;static Zar z[400];static int nz;
typedef struct{v3 p;f w,h;f j;int typ;}Okno;
/* okna v celnich zdech, normala vzdy ke kamere */
static const Okno ok[]={{{2.6f,1.55f,17.6f},.95f,.68f,1.25f,1},{{2.6f,4.0f,17.6f},.36f,.44f,.75f,0},{{6.75f,1.65f,19},.50f,.62f,1,0},{{8.25f,1.65f,19},.50f,.62f,1,0},{{6.9f,4.42f,19.35f},.36f,.36f,.55f,0}};
#define OKEN 5
typedef struct{f x,z,h;}Strom;static const Strom st[]={{-1.6f,15.6f,3.3f},{-5.2f,22,6.6f},{-8.6f,25,8.2f},{-2.4f,27,7.6f},{11.6f,22.5f,6.8f},{14.6f,26,8.8f},{11.0f,29,9.0f},{-12.5f,29,9},{17.8f,23,6.2f},{-6.2f,31,9.5f},{6,31,9.8f},{2,33,9.2f},{20,31,9.5f},{-16,24,7}};
#define STROMU 14
static v3 bar[4]={{1,.60f,.24f},{1,.13f,.07f},{.16f,.80f,.28f},{.22f,.46f,1}};
static f zem(f x,f y){f h=.10f*(sum2(x*.35f,y*.35f,3)-.5f)*2+.035f*(sum2(x*1.3f,y*1.3f,4)-.5f)*2;h+=.0035f*(sum2(x*26,y*26,5)-.5f);
 h+=.55f*ss(14.5f,9,y)*(.5f+.5f*sinf(x*.55f+.6f))*.35f; f c=5.3f+.9f*sinf((y-19)*.28f);h-=.10f*ss(.75f,.35f,fabsf(x-c))*ss(8,11,y);
 h+=.20f*expf(-fabsf(y-17.1f)*1.4f)*ss(2.9f,1.2f,fabsf(x-2.6f)); return h;}
static inline f stit(v3 p,f zc,f hrb,f sn,f cs){return fabsf(p.z-zc)*sn+(p.y-hrb)*cs;} /* sedlova strecha, hreben podle x */
static inline f strom(v3 p,Strom s,int cislo){f X=p.x-s.x,Z=p.z-s.z;f r=sqrtf(X*X+Z*Z);f ob=maxf(r-s.h*.36f,p.y-s.h-.1f);if(ob>.6f)return ob;f y=p.y;f pat=s.h*.135f;f u=y/pat;f fr=u-floorf(u);f a=atan2f(Z,X);
 f R=(s.h-y)*.315f*(1.06f-.36f*fr)+.02f;R*=1+.13f*sinf(a*9+floorf(u)*2.1f)*(1-fr)+.16f*(sum2(a*7+cislo*9,y*7,60)-.5f);R-=.10f*(sum2(a*23,y*19,61)-.5f);f d=(r-R)*.62f;d=maxf(d,.25f-y);return minf(d,maxf(r-.11f,y-.6f));}
static f mapa(v3 p,int*m){f d=p.y-zem(p.x,p.z);d*=.85f;*m=SNIH;
#define D(v,M) {f q_=(v);if(q_<d){d=q_;*m=M;}}
 f obal=kvadr(add(p,V(-4.7f,-3.4f,-20)),5.4f,3.6f,3.4f);if(obal>.8f){D(obal,ZED)}else{
  v3 a=add(p,V(-4.6f,-1.6f,-21.4f)); /* hlavni dum */
  f sn=.66f,cs=.751f;
  f t=maxf(kvadr(a,4.5f,4,2.4f),stit(p,21.4f,5.75f,sn,cs));
  v3 b=add(p,V(-2.6f,-1.6f,-19.4f));f kr=fabsf(p.x-2.6f)*.75f+(p.y-5.55f)*.661f;f t2=maxf(kvadr(b,1.85f,4,1.8f),kr);
  v3 c=add(p,V(-6.9f,-4.2f,-20.6f));f kv=fabsf(p.x-6.9f)*.74f+(p.y-5.38f)*.672f;f t3=maxf(kvadr(c,.62f,1,1.25f),kv);
  f ze=minf(t,minf(t2,t3));
  /* vyklenky oken */
  for(int i=0;i<OKEN;i++){v3 q=add(p,mul(ok[i].p,-1));f o=kvadr(q,ok[i].w,ok[i].h,.13f);ze=maxf(ze,-o);}
  v3 dv=add(p,V(-5.3f,-1.22f,-19));ze=maxf(ze,-kvadr(dv,.46f,1.02f,.10f));
  D(ze,ZED)
  for(int i=0;i<OKEN;i++){v3 q=add(p,mul(ok[i].p,-1));D(kvadr(add(q,V(0,0,-.14f)),ok[i].w,ok[i].h,.02f),OKNO)
   f ram=maxf(kvadr(add(q,V(0,0,.01f)),ok[i].w+.085f,ok[i].h+.085f,.035f),-kvadr(q,ok[i].w,ok[i].h,.3f));f sp=ok[i].typ?ok[i].w*.5f:ok[i].w;f qx=q.x;qx-=sp*2*roundf(cl(qx/(sp*2),-1,1)*1.f)*(ok[i].typ?.5f:0);
   f pr=minf(maxf(fabsf(ok[i].typ?fabsf(q.x)-ok[i].w*.34f:q.x)-.022f,fabsf(q.y)-ok[i].h),maxf(fabsf(q.y-ok[i].h*.25f)-.022f,fabsf(q.x)-ok[i].w));ram=minf(ram,maxf(pr,fabsf(q.z-.07f)-.03f));D(ram,DREVO)
   v3 pa=add(q,V(0,ok[i].h+.13f,.10f));D(kvadr(pa,ok[i].w+.14f,.03f,.11f)-.008f,DREVO)D(kvadr(add(pa,V(0,-.065f,0)),ok[i].w+.11f,.022f,.085f)-.03f,SNIH)}
  D(kvadr(add(dv,V(0,0,-.09f)),.46f,1.02f,.03f),DVERE)
  D(maxf(kvadr(add(dv,V(0,-.03f,.02f)),.55f,1.10f,.04f),-kvadr(dv,.46f,1.06f,.3f)),DREVO)
  {v3 q=add(p,V(-5.3f,-1.5f,-18.85f));f r=sqrtf(q.x*q.x+q.y*q.y)-.21f;f an=atan2f(q.y,q.x);D(sqrtf(r*r+q.z*q.z)-.062f-.02f*sinf(an*17)*sinf(an*5+1),JEHLICI)}
  /* strechy: deska a na ni snih */
  #define DESKA(s,mx) {f s_=(s);f de=maxf(fabsf(s_-.06f)-.06f,mx);D(de,STRECHA)f tl=.17f+.10f*(sum2(p.x*1.1f,p.z*1.1f+p.y,8)-.5f);f sh=s_-.12f-tl*.5f,bx=(mx)+.05f;f A=maxf(fabsf(sh)-tl*.5f+.10f,0),B=maxf(bx+.10f,0);D(sqrtf(A*A+B*B)-.10f,SNIH)}
  DESKA(stit(p,21.4f,5.75f,sn,cs),maxf(fabsf(p.x-4.6f)-4.85f,fabsf(p.z-21.4f)-2.85f))
  DESKA(kr,maxf(fabsf(p.x-2.6f)-2.25f,fabsf(p.z-19.6f)-2.35f))
  DESKA(kv,maxf(fabsf(p.x-6.9f)-.88f,maxf(fabsf(p.z-20.4f)-1.35f,-99)))
  {f po=(p.y-2.72f)*.94f+(19-p.z)*-.342f*-1;DESKA(po,maxf(fabsf(p.x-5.3f)-.85f,maxf(p.z-19.05f,18-p.z)))}
  for(int i=-1;i<2;i+=2)D(kvadr(add(p,V(-5.3f-i*.72f,-1.2f,-18.15f)),.05f,1.25f,.05f),DREVO)
  v3 ko=add(p,V(-8.3f,-5.5f,-21.9f));D(kvadr(ko,.36f,1.1f,.32f),CIHLA)D(kvadr(add(ko,V(0,-1.12f,0)),.43f,.05f,.39f),CIHLA)D(kvadr(add(ko,V(0,-1.24f,0)),.33f,.02f,.29f)-.07f,SNIH)}
 for(int i=0;i<STROMU;i++)D(strom(p,st[i],i),JEHLICI)
 {v3 q=add(p,V(-8.15f,-.02f,-15.2f));f o=koule(add(q,V(0,-.8f,0)),1.2f);if(o>.3f){D(o,SNIH)}else{f s=smin(koule(add(q,V(0,-.36f,0)),.46f),koule(add(q,V(0,-1.02f,0)),.33f),.06f);s=smin(s,koule(add(q,V(0,-1.50f,0)),.23f),.04f);D(s,SNIH)
  D(usecka(q,V(-.02f,1.50f,-.22f),V(-.08f,1.47f,-.44f),.026f),MRKEV)for(int i=-1;i<2;i+=2)D(koule(add(q,V(-i*.085f+.07f,-1.57f,.205f)),.024f),UHEL)for(int i=0;i<3;i++)D(koule(add(q,V(.10f,-.88f-i*.13f,.300f-.03f*i)),.028f),UHEL)
  f r=sqrtf(q.x*q.x+q.z*q.z);f sa=r-.21f;D(sqrtf(sa*sa+(q.y-1.29f)*(q.y-1.29f))-.06f,SALA)D(usecka(q,V(.12f,1.27f,-.20f),V(.17f,.88f,-.36f),.052f),SALA)
  D(maxf(r-.27f,fabsf(q.y-1.69f)-.018f),UHEL)D(maxf(r-.17f,fabsf(q.y-1.84f)-.15f),UHEL)
  for(int i=-1;i<2;i+=2)D(usecka(q,V(i*.28f,1.10f,0),V(i*.72f,1.36f,-.08f),.016f),DREVO)}}
 return d;}
static void pridej(v3 a,v3 b,int n,int od,f pruh){for(int i=0;i<n;i++){f u=(i+.5f)/n;v3 p=mixv(a,b,u);p.y-=pruh*sinf(u*PI2*.5f*roundf(n/7.f+.5f))*sinf(u*PI2*.5f*roundf(n/7.f+.5f));z[nz].p=p;z[nz++].g=(i+od)%4;}}
static void svetylka(void){nz=0;
 pridej(V(4.85f,3.30f,18.50f),V(9.45f,3.30f,18.50f),27,0,.08f);          /* okap */
 pridej(V(.33f,3.48f,17.20f),V(2.6f,5.52f,17.20f),17,1,0);pridej(V(2.6f,5.52f,17.20f),V(4.87f,3.48f,17.20f),17,2,0); /* stit */
 pridej(V(6.02f,4.42f,19.0f),V(6.9f,5.36f,19.0f),6,0,0);pridej(V(6.9f,5.36f,19.0f),V(7.78f,4.42f,19.0f),6,2,0);
 pridej(V(4.45f,2.42f,17.97f),V(6.15f,2.42f,17.97f),10,3,0);
 for(int i=0;i<64;i++){f u=(i+.7f)/64;f y=.45f+u*2.75f;f a=u*PI2*7.5f;f r=(3.3f-y)*.335f+.05f;z[nz].p=V(-1.6f+r*cosf(a),y,15.6f+r*sinf(a));z[nz++].g=i%4;}}
static v3 mes;static v3 paprsek(f x,f y){return nor(V(x*.46f,y*.46f+.10f,1));}
static v3 nebe(v3 d){f y=maxf(d.y,0);v3 c=mixv(V(.0130f,.0185f,.0330f),V(.0016f,.0030f,.0085f),powf(cl(y*2.2f,0,1),.6f));return add(c,mul(V(.030f,.017f,.009f),expf(-y*9)*expf(-(d.x-.25f)*(d.x-.25f)*5)*.35f));}
static void pozadi(v3 d,v3*o){v3 c=nebe(d);f X=d.x/d.z,Y=d.y/d.z;f sx=X*230,sy=Y*230;int i=(int)floorf(sx),j=(int)floorf(sy);f h=rnd(i,j,3);if(h>.962f&&Y>.02f){f dx=sx-i-.2f-.6f*rnd(i,j,4),dy=sy-j-.2f-.6f*rnd(i,j,5);c=add(c,mul(V(.7f,.8f,1),expf(-(dx*dx+dy*dy)*75)*(h-.962f)*16*ss(.06f,.3f,Y)));}
 for(int v=0;v<2;v++){f n=v?34:22,hr=(v?.055f:.085f)+(v?.035f:.05f)*(sum2(X*3+v*7,1,90+v)*2-1);f q=X*n;int s=(int)floorf(q);f e=0;for(int k=s-1;k<=s+1;k++){f cx=k+.2f+.6f*rnd(k,v,91),vy=(v?.030f:.052f)*(.55f+.6f*rnd(k,v,92));f u=1-fabsf(q-cx)/.62f;if(u>0)e=maxf(e,vy*u*(.86f+.14f*sinf(u*26)));}
  f hh=hr+e;f a=ss(hh+.0015f,hh-.0015f,Y);v3 l=v?V(.0052f,.0080f,.0150f):V(.0088f,.0130f,.0235f);l=add(l,mul(V(.006f,.008f,.012f),ss(.45f,.8f,sum2(X*160,Y*210,95+v))*.5f));
  if(v==0||1)c=mixv(c,l,a);}
 o[0]=add(o[0],c);}
static v3 okno(v3 p,const Okno*w){f x=(p.x-w->p.x)/w->w,y=(p.y-w->p.y)/w->h;v3 c=mul(mixv(V(1,.40f,.10f),V(1,.62f,.27f),cl(y*.5f+.5f,0,1)),1.15f*w->j);f za=ss(.62f,.70f,fabsf(x)+.07f*sinf(y*3+1)*(1-y)*.5f);c=mul(c,1-.50f*za*(.75f+.25f*sinf(x*55)));
 c=mul(c,.80f+.35f*expf(-(x*x*1.5f+(y-.35f)*(y-.35f)*2)));
 if(w->typ){f ty=(y+1)*.5f;f tx=fabsf(x-.02f);f r=(.84f-ty)*.46f*(1.05f-.3f*(ty*6-floorf(ty*6)));if(ty<.84f&&tx<r){c=mul(c,.10f);f a=ty*17,b=(x+.5f)*13;int I=(int)floorf(b),J=(int)floorf(a);f q=rnd(I,J,33);if(q>.45f){f dx=b-I-.5f,dy=a-J-.5f;v3 l=bar[(int)(q*97)%4];c=add(c,mul(l,1.6f*expf(-(dx*dx+dy*dy)*22)));}}f s=expf(-((x-.02f)*(x-.02f)*180+(ty-.86f)*(ty-.86f)*400));c=add(c,mul(V(1,.8f,.4f),2*s));}
 return c;}
static void osvetli(v3 p,v3 n,v3 d,int m,f s,v3*o){v3 al;f le=0;v3 n0=n;
 switch(m){case SNIH:{al=V(.80f,.84f,.90f);f e=.018f;f a=sum2(p.x*42,p.z*42+p.y*30,21),b=sum2(p.x*42+e*42,p.z*42+p.y*30,21),c=sum2(p.x*42,p.z*42+p.y*30+e*42,21);f k=.10f*ss(26,9,s);n=nor(add(n,V((a-b)*k*2,0,(a-c)*k*2)));le=.05f;}break;
  case ZED:{f y=p.y/.165f;f fr=y-floorf(y);f dr=sum2(p.x*1.6f+7*floorf(y),p.y*38,22);al=mul(V(.26f,.125f,.062f),.65f+.6f*dr);al=mul(al,.35f+.65f*ss(0,.14f,fr)*ss(1,.93f,fr));n=nor(add(n,V(0,(fr-.5f)*-.7f,0)));}break;
  case STRECHA:al=V(.10f,.055f,.035f);break;case DREVO:al=V(.60f,.56f,.50f);break;case DVERE:{al=V(.34f,.035f,.025f);f px=fabsf(fabsf(p.x-5.3f)-.22f),py=p.y-1.2f;if(fabsf(px-.15f)<.014f&&fabsf(fabsf(py)-.0f-.46f)<.36f)al=mul(al,.4f);}break;
  case CIHLA:{f y=p.y/.09f;int J=(int)floorf(y);f x=(p.x+p.z)/.22f+.5f*(J&1);int I=(int)floorf(x);f a=y-J,b=x-I;al=mul(V(.30f,.11f,.07f),.6f+.6f*rnd(I,J,24));if(a<.14f||b<.07f)al=V(.20f,.18f,.17f);}break;
  case JEHLICI:{f g=sum3(p.x*9,p.y*9,p.z*9,25);al=mul(V(.030f,.062f,.034f),.6f+.9f*g);f sn=ss(.30f,.62f,n.y+.55f*(sum3(p.x*3.1f,p.y*3.1f,p.z*3.1f,26)-.45f));al=mixv(al,V(.72f,.77f,.84f),sn*.9f);}break;
  case MRKEV:al=V(.80f,.25f,.04f);break;case UHEL:al=V(.018f,.018f,.022f);break;case SALA:al=((int)floorf((p.y+atan2f(p.z-15.2f,p.x-8.15f)*.25f)*13)&1)?V(.62f,.05f,.04f):V(.65f,.62f,.55f);break;
  case OKNO:{const Okno*w=ok;f nej=9;for(int i=0;i<OKEN;i++){v3 q=add(p,mul(ok[i].p,-1));f e=maxf(fabsf(q.x)-ok[i].w,fabsf(q.y)-ok[i].h)+fabsf(q.z);if(e<nej){nej=e;w=ok+i;}}o[0]=add(o[0],okno(p,w));return;}
  default:al=V(.5f,.5f,.5f);}
 f ao=zakryti(p,n0,.9f);v3 L=mul(V(.0115f,.0170f,.0300f),(.42f+.58f*n.y)*ao*.95f+.06f*ao);
 f nl=dot(n,mes);if(nl>0)L=add(L,mul(V(.030f,.044f,.072f),nl*stin(add(p,mul(n0,.02f)),mes,16,9)));
 L=add(L,mul(V(.010f,.0135f,.021f),maxf(dot(n,nor(V(-.1f,.12f,-1))),0)*ao));
 for(int i=0;i<OKEN;i++){v3 q=add(ok[i].p,mul(p,-1));q.z-=.06f;f r2=dot(q,q);f r=sqrtf(r2);v3 l=mul(q,1/r);f cw=l.z;if(cw<=0)continue;f cp=dot(n,l);if(cp<=0)continue;f e=ok[i].w*ok[i].h*4*ok[i].j*cw*cp/(3.14f*(r2+.35f));if(e<.0012f)continue;f sh=r<14?stin(add(p,mul(n0,.03f)),l,r-.35f,10):1;L=add(L,mul(V(1,.50f,.17f),e*sh*(m==SNIH?2.1f:1.1f)));}
 /* lampa nad dvermi */{v3 q=add(V(5.3f,2.38f,18.45f),mul(p,-1));f r2=dot(q,q);f r=sqrtf(r2);v3 l=mul(q,1/r);f cp=dot(n,l);if(cp>0&&r<9){f sh=stin(add(p,mul(n0,.03f)),l,r-.1f,7);L=add(L,mul(V(1,.60f,.26f),.80f*cp*sh/(r2+.12f)));}}
 o[0]=add(o[0],mulv(al,L));
 for(int i=0;i<nz;i++){v3 q=add(z[i].p,mul(p,-1));f r2=dot(q,q);if(r2>22)continue;f cp=dot(n,q)/sqrtf(r2+1e-4f)*.8f+.2f;if(cp<=0)continue;f e=.0135f*cp/(r2+.012f)*(1-r2/22);o[1+z[i].g]=add(o[1+z[i].g],mulv(al,mul(bar[z[i].g],e*ao)));}
 f ml=1-expf(-maxf(s-15,0)*.016f);for(int k=0;k<K;k++)o[k]=mul(o[k],1-ml);o[0]=add(o[0],mul(V(.0105f,.0150f,.0270f),ml));}
static void zare(v3 d,f s,v3*o){for(int i=0;i<nz;i++){v3 q=add(z[i].p,mul(oko,-1));f t=dot(q,d);f r2=dot(q,q)-t*t;if(r2>.36f)continue;if(t>s+.16f)continue;f j=.0f;j=2.6f*ss(.030f*.030f,.016f*.016f,r2)+.085f*expf(-r2*260)+.016f*expf(-r2*22);v3 c=mixv(bar[z[i].g],V(1,.9f,.75f),.35f*ss(.0008f,0,r2));o[1+z[i].g]=add(o[1+z[i].g],mul(c,j));}
 v3 q=add(V(5.3f,2.38f,18.45f),mul(oko,-1));f t=dot(q,d);f r2=dot(q,q)-t*t;if(t<s+.2f)o[0]=add(o[0],mul(V(1,.66f,.30f),2.2f*ss(.006f,.003f,r2)+.10f*expf(-r2*30)+.02f*expf(-r2*3)));
 /* zar oken v padajicim snehu */for(int i=0;i<OKEN;i++){v3 w=add(ok[i].p,mul(oko,-1));f t2=w.z/d.z;v3 h=mul(d,t2);f dx=maxf(fabsf(h.x-w.x)-ok[i].w,0),dy=maxf(fabsf(h.y-w.y)-ok[i].h,0);f r=dx*dx+dy*dy;if(s>t2-2)o[0]=add(o[0],mul(V(1,.50f,.18f),ok[i].j*(.030f*expf(-r*3.2f)+.012f*expf(-r*.45f))));}}
static f*vl;static f vah[K];static int hot;
#define VLOCEK 8500
static void pripravit(f t){if(!hot){hot=1;jmeno_sceny="zima";AR=W/(f)H;oko=V(0,1.75f,0);mes=nor(V(-.62f,.52f,-.42f));svetylka();nacti_zaklad();vl=malloc((size_t)W*H*2*sizeof(f));}
 vah[0]=1;for(int g=0;g<4;g++){f w=.5f+.5f*sinf(PI2*(3*t+g*.25f));vah[1+g]=.50f+.75f*w*w;}
 memset(vl,0,(size_t)W*H*2*sizeof(f));
 for(int i=0;i<VLOCEK;i++){f zz=.9f+powf(rnd(i,1,40),.62f)*19;f sir=zz*.46f*AR*2.25f,vys=zz*.46f*2.5f+.5f;f rych=.62f+.5f*rnd(i,4,40);int n=(int)roundf(rych*20/vys);if(n<1)n=1;f y=rnd(i,3,40)-t*n;y-=floorf(y);
  f fz=rnd(i,5,40)*PI2;int kk=1+(int)(rnd(i,6,40)*3);int kol=(int)roundf(.5f+rnd(i,9,40)*1.3f*(zz<6?1:0));f x=rnd(i,2,40)+(f)kol*t*.5f*2;x-=floorf(x);f X=(x-.5f)*sir+.10f*sinf(PI2*kk*t+fz)+.04f*sinf(PI2*(kk+4)*t+fz*2),Y=(y-.5f)*vys+.10f*zz;
  f sx=X/zz/.46f,sy=(Y/zz-.10f)/.46f;f px=(sx/AR+1)*.5f*W,py=(1-sy)*.5f*H;f r=(.0085f+.0075f*rnd(i,7,40))/zz/.46f*.5f*H;f roz=(zz<3.2f?(3.2f-zz)*.0052f:0)*H*.5f;f R=sqrtf(r*r+roz*roz)+.55f*H/2160.f;f sila=.50f*(r*r+.15f)/(R*R)*(.6f+.4f*rnd(i,8,40));if(zz<3.2f)sila=minf(sila*1.3f,.16f);
  int x0=(int)(px-R*1.6f),x1=(int)(px+R*1.6f)+1,y0=(int)(py-R*1.6f),y1=(int)(py+R*1.6f)+1;if(x1<0||y1<0||x0>=W||y0>=H)continue;
  for(int b=y0<0?0:y0;b<=y1&&b<H;b++)for(int a=x0<0?0:x0;a<=x1&&a<W;a++){size_t ix=(size_t)b*W+a;if(hl[ix]<zz)continue;f dx=a+.5f-px,dy=b+.5f-py;f q=(dx*dx+dy*dy)/(R*R);if(q>2.5f)continue;f v=sila*ss(1.5f,.25f,q);vl[ix*2]+=v;vl[ix*2+1]+=v*ss(12,17,zz);}}}
static void sloupec(int y,f*r,f t){for(int x=0;x<W;x++){size_t ix=(size_t)y*W+x;f*q=vr+ix*K*3;v3 c=V(0,0,0);for(int k=0;k<K;k++)c=add(c,mul(V(q[k*3],q[k*3+1],q[k*3+2]),vah[k]));
  f a=vl[ix*2],b=vl[ix*2+1];if(a>0){f X=(x+.5f)/W-.63f,Y=(y+.5f)/H-.55f;f te=expf(-(X*X*9+Y*Y*12));c=add(c,add(mul(V(.085f,.105f,.145f),a),mul(V(.42f,.21f,.085f),b*te)));}
  /* kour z komina */{f X=((x+.5f)/W*2-1)*AR,Y=1-(y+.5f)/H*2;v3 k=add(V(8.3f,6.75f,21.9f),mul(oko,-1));f cx=k.x/k.z/.46f,cy=(k.y/k.z-.10f)/.46f;f h=Y-cy;if(h>0&&h<.55f&&fabsf(X-cx)<.5f){f st=cx+h*h*.55f+.03f*sinf(h*9-PI2*2*t)*h*3;f si=.014f+h*.15f;f u=(X-st)/si;f n=0;for(int k2=0;k2<2;k2++){f ph=t*4+k2*.5f;ph-=floorf(ph);int ci=((int)floorf(t*4+k2*.5f)%4+4)%4;f w=1-fabsf(ph*2-1);n+=w*fbm3((X-st)*9+ci*5+k2*3,(h-ph*.10f)*9,ci+k2*7,4,70);}
    f a2=expf(-u*u*1.6f)*ss(0,.03f,h)*ss(.55f,.05f,h)*ss(.22f,.62f,n)*.42f;c=mixv(c,V(.018f,.023f,.035f),a2);}}
  f vx=(x+.5f)/W*2-1,vy=(y+.5f)/H*2-1;f vg=1-.34f*(vx*vx*.8f+vy*vy*.7f);r[x*3]=c.x*vg;r[x*3+1]=c.y*vg;r[x*3+2]=c.z*vg;}}
