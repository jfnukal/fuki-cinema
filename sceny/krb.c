/* Krb, stromecek a puncochy. Ohen ma tri prolinajici se prubehy, proto se smycka zavre beze svu. */
#define K 6
#define VZORKU 4
#include "vrstvy.h"
enum{ZED=1,PODLAHA,CIHLA,RIMSA,POLENO,ZAR,JEHLICI,OZDOBA,PUNC,LEM,DAREK,STUHA,KOBEREC,SVICE,POPEL,RAM,OBRAZ,LISTA};
typedef struct{v3 p;int g;}Zar;static Zar z[300];static int nz;
static v3 bar[4]={{1,.62f,.26f},{1,.50f,.16f},{1,.70f,.36f},{1,.34f,.12f}};
#define KX .88f
#define KZ 5.0f
static const v3 STR={2.98f,0,4.12f};
typedef struct{v3 p;v3 r;int c;f ot;}Dar;static const Dar da[]={{{2.02f,.19f,3.42f},{.24f,.19f,.20f},0,.35f},{{2.48f,.13f,3.10f},{.20f,.13f,.15f},1,-.3f},{{2.16f+.02f,.0f+.22f,3.95f},{.21f,.22f,.21f},2,.15f},{{2.05f,.47f,3.43f},{.14f,.09f,.12f},2,-.15f}};
typedef struct{v3 p;f r;int c;}Ozd;static Ozd oz[70];static int noz;
static inline v3 otoc(v3 p,f a){f c=cosf(a),s=sinf(a);return V(p.x*c-p.z*s,p.y,p.x*s+p.z*c);}
static f vetve(v3 p){v3 q=add(p,mul(STR,-1));f r=sqrtf(q.x*q.x+q.z*q.z);f h=2.75f;f ob=maxf(r-1.15f,q.y-h);if(ob>.5f)return ob;f y=q.y-.35f;f u=y/.30f,fr=u-floorf(u);f a=atan2f(q.z,q.x);
 f R=(h-q.y)*.40f*(1.08f-.34f*fr)+.01f;R*=1+.10f*sinf(a*8+floorf(u)*1.7f)*(1-fr);R-=.12f*(sum2(a*16+50,q.y*15,61)-.4f)+.05f*(sum2(a*50+90,q.y*44,62)-.5f);f d=maxf((r-R)*.55f,.33f-q.y);return minf(d,maxf(r-.06f,q.y-.5f));}
static f girl(v3 p){f d=9;/* girlanda po rimse */f x=p.x-KX;if(fabsf(x)>1.45f)return 9;f u=(x+1.45f)/2.9f*3;f v=u-floorf(u);f y=1.56f-.13f*sinf(v*3.1416f);v3 q=V(0,p.y-y,p.z-(KZ-.40f));f r=.060f+.045f*(sum3(p.x*26,p.y*26,p.z*26,44)-.35f)+.02f*(sum3(p.x*60,p.y*60,p.z*60,45)-.5f);return (sqrtf(q.y*q.y+q.z*q.z)-r)*.6f;}
static f puncocha(v3 q,int*m){f a=usecka(V(q.x,q.y,q.z*1.6f),V(0,0,0),V(0,-.30f,0),.078f),b=usecka(V(q.x,q.y,q.z*1.6f),V(0,-.33f,0),V(.12f,-.39f,0),.070f);f d=smin(a,b,.05f)*.75f;f l=kvadr(add(q,V(0,-.045f,0)),.085f,.045f,.05f)-.016f;d=maxf(d,q.y-.05f);*m=PUNC;if(l<d){d=l;*m=LEM;}return d;}
static f mapa(v3 p,int*m){f d=p.y;*m=PODLAHA;int q;
#define D(v,M) {f q_=(v);if(q_<d){d=q_;*m=M;}}
 {f e=kvadr(add(p,V(-.65f,-.0f,-3.45f)),1.75f,.018f+.006f*sum2(p.x*90,p.z*90,30),.85f);D(e,KOBEREC)}
 D(KZ+.35f-p.z,ZED)D(kvadr(add(p,V(0,-.09f,-KZ-.33f)),20,.09f,.03f),LISTA)
 v3 k=add(p,V(-KX,0,-KZ));
 f te=kvadr(add(k,V(0,-.72f,0)),1.25f,.75f,.32f);f nik=maxf(fabsf(k.x)-.66f,maxf(k.y-.62f-.28f*sqrtf(maxf(1-(k.x/.66f)*(k.x/.66f),0)),-.2f-k.y));nik=maxf(nik,k.z-.22f);te=maxf(te,-nik);D(te,CIHLA)
 D(kvadr(add(k,V(0,-.04f,.55f)),1.45f,.045f,.34f)-.01f,CIHLA)
 D(kvadr(add(k,V(0,-3,.08f)),.98f,1.5f,.22f),CIHLA)
 D(kvadr(add(k,V(0,-1.53f,.10f)),1.45f,.055f,.36f)-.012f,RIMSA)
 if(k.y<.75f&&fabsf(k.x)<.8f){D(maxf(k.y-.10f-.07f*fbm3(p.x*12,p.z*12,.5f,4,31),kvadr(k,.6f,.4f,.25f)),POPEL)
  D(usecka(k,V(-.42f,.17f,-.08f),V(.40f,.19f,-.13f),.075f)-.012f*sum2(p.x*30,p.y*50,32),POLENO)D(usecka(k,V(-.36f,.18f,.10f),V(.43f,.17f,.07f),.070f)-.012f*sum2(p.x*30,p.y*50,33),POLENO)
  D(usecka(k,V(-.33f,.33f,.04f),V(.24f,.30f,-.10f),.068f)-.012f*sum2(p.x*30,p.y*50,34),POLENO)D(usecka(k,V(-.05f,.22f,-.12f),V(.34f,.43f,.10f),.052f)-.010f*sum2(p.x*30,p.y*50,35),POLENO)}
 D(girl(p),JEHLICI)
 for(int i=0;i<4;i++){v3 s=add(k,V(-(-.93f+i*.62f),-1.30f,.505f));if(koule(add(s,V(0,.15f,0)),.3f)<.25f){int mm;f v=puncocha(s,&mm);D(v,mm)}}
 /* svicky a obraz na rimse */
 for(int i=0;i<3;i++){f x=i<2?-1.34f+i*.17f:1.22f,h=i==0?.15f:i==1?.10f:.13f;v3 s=add(k,V(-x,-1.60f-h,.02f));D(maxf(sqrtf(s.x*s.x+s.z*s.z)-.042f,fabsf(s.y)-h)-.006f,SVICE)}
 {v3 s=add(k,V(0,-2.35f,.31f));D(kvadr(s,.56f,.40f,.03f),OBRAZ)D(maxf(kvadr(s,.64f,.48f,.05f),-kvadr(s,.54f,.38f,.3f))-.01f,RAM)}
 D(vetve(p),JEHLICI)
 if(fabsf(p.x-STR.x)<1.4f)for(int i=0;i<noz;i++){v3 s=add(p,mul(oz[i].p,-1));f r2=dot(s,s);if(r2<.16f){D(sqrtf(r2)-oz[i].r,OZDOBA)}else{f a=sqrtf(r2)-.2f;if(a<d&&a<.3f)d=minf(d,a);}}
 for(int i=0;i<4;i++){v3 s=otoc(add(p,mul(da[i].p,-1)),da[i].ot);f o=kvadr(s,da[i].r.x,da[i].r.y,da[i].r.z)-.008f;if(o<.3f){D(o,DAREK)f st=minf(fabsf(s.x),fabsf(s.z))-.022f;D(maxf(o-.006f,st),STUHA)
  v3 b=add(s,V(0,-da[i].r.y-.03f,0));for(int j=-1;j<2;j+=2){v3 c=add(b,V(-j*.055f,0,0));f e=sqrtf(c.x*c.x*.55f+c.y*c.y*1.6f)-.034f;D(sqrtf(e*e+maxf(fabsf(c.z)-.016f,0)*maxf(fabsf(c.z)-.016f,0))-.008f,STUHA)}}}
 return d;}
static v3 paprsek(f x,f y){return nor(V(x*.46f,y*.46f-.035f,1));}
static void pozadi(v3 d,v3*o){}
static const v3 ohen={KX,.48f,KZ-.12f};
static void osvetli(v3 p,v3 n,v3 d,int m,f s,v3*o){v3 al;f le=0,hl2=20;v3 n0=n;v3 k=add(p,V(-KX,0,-KZ));
 switch(m){case ZED:{f a=sum2(p.x*3,p.y*3,40)*.5f+sum2(p.x*11,p.y*11,41)*.3f;al=mul(V(.20f,.17f,.15f),.8f+.3f*a);}break;
  case PODLAHA:{f b=p.x/.20f;int I=(int)floorf(b);f fr=b-I;f z0=p.z+1.7f*rnd(I,1,42);int J=(int)floorf(z0/1.7f);f g=sum2(p.x*34+I*9,p.z*2.4f,43)*.6f+sum2(p.x*90,p.z*6,44)*.4f;al=mul(V(.22f,.105f,.050f),(.55f+.5f*rnd(I,J,45))*(.65f+.6f*g));f sp=minf(fr,1-fr)*.2f;f z1=z0/1.7f-J;sp=minf(sp,minf(z1,1-z1)*1.7f);al=mul(al,.25f+.75f*ss(.001f,.006f,sp));le=.22f;hl2=36;}break;
  case CIHLA:{f X=fabsf(n.x)>.6f?p.z:p.x,Y=fabsf(n.y)>.6f?p.z:p.y;f b=Y/.085f;int J=(int)floorf(b);f a=X/.235f+.5f*(J&1);int I=(int)floorf(a);f sp=minf(minf(b-J,1-b+J)*.085f,minf(a-I,1-a+I)*.235f);f q=ss(.004f,.010f,sp+.004f*(sum2(X*34,Y*34,46)-.5f));al=mixv(V(.21f,.185f,.165f),mul(V(.31f,.115f,.070f),.55f+.45f*rnd(I,J,47)+.40f*fbm3(X*22,Y*22,.5f,5,48)),q);n=nor(add(n,mul(V(fbm3(X*30,Y*30,.5f,4,49)-.47f,fbm3(X*30,Y*30,.5f,4,50)-.47f,0),.30f)));f saze=k.y<1.0f&&fabsf(k.x)<.64f&&k.z>-.30f?1:0;al=mul(al,1-.75f*saze);}break;
  case RIMSA:{f g=sum2(p.x*3,p.y*50+p.z*40,51)*.6f+sum2(p.x*9,p.y*140+p.z*120,52)*.4f;al=mul(V(.24f,.115f,.050f),.5f+.9f*g);le=.12f;}break;
  case POLENO:{f g=sum2(p.x*8,p.y*60+p.z*60,53);al=mul(V(.10f,.055f,.035f),.4f+.8f*g);f z2=ss(.44f,.64f,fbm3(p.x*13,p.y*13+p.z*9,.5f,5,54))*ss(.3f,-.5f,n.y);o[1]=add(o[1],mul(V(1,.20f,.03f),1.1f*z2));}break;
  case POPEL:{al=V(.06f,.055f,.05f);f z2=ss(.46f,.66f,fbm3(p.x*19,p.z*19+p.y*23,.5f,5,55));o[2]=add(o[2],mul(V(1,.20f,.03f),.9f*z2));}break;
  case JEHLICI:al=mul(V(.050f,.105f,.045f),.45f+1.1f*sum3(p.x*34,p.y*34,p.z*34,56));break;
  case OZDOBA:{int c=0;f nej=9;for(int i=0;i<noz;i++){v3 q=add(p,mul(oz[i].p,-1));f r=fabsf(sqrtf(dot(q,q))-oz[i].r);if(r<nej){nej=r;c=oz[i].c;}}al=c==0?V(.55f,.030f,.025f):c==1?V(.62f,.38f,.11f):V(.50f,.48f,.46f);le=.65f;hl2=70;}break;
  case PUNC:{f x=p.x-KX+.93f;int i=(int)roundf(x/.62f);f v=sinf(p.x*420)*sinf(p.y*420);al=mul(i&1?V(.055f,.20f,.075f):V(.50f,.030f,.025f),.85f+.25f*v);}break;case LEM:al=mul(V(.68f,.63f,.55f),.75f+.4f*sum3(p.x*90,p.y*90,p.z*90,57));break;
  case DAREK:{int c=0;f nej=9;for(int i=0;i<4;i++){v3 s2=otoc(add(p,mul(da[i].p,-1)),da[i].ot);f e=fabsf(kvadr(s2,da[i].r.x,da[i].r.y,da[i].r.z)-.008f);if(e<nej){nej=e;c=da[i].c;}}al=c==0?V(.46f,.035f,.030f):c==1?V(.60f,.52f,.40f):V(.045f,.17f,.085f);le=.10f;}break;
  case STUHA:al=V(.66f,.43f,.14f);le=.35f;break;case SVICE:al=V(.72f,.64f,.50f);o[4]=add(o[4],mul(V(1,.42f,.12f),.28f*ss(-.12f,.05f,p.y-1.80f)));break;
  case KOBEREC:{f x=fabsf(p.x-.65f)/1.75f,y=fabsf(p.z-3.45f)/.85f;f e=maxf(1-(1-x)*1.75f/.85f,y);al=e>.86f?V(.36f,.27f,.15f):e>.78f?V(.15f,.02f,.02f):V(.25f,.030f,.028f);if(e<.78f){f a=fabsf(sinf(p.x*7.5f))+fabsf(sinf(p.z*7.5f));if(fabsf(a-1)<.07f)al=V(.34f,.24f,.12f);}al=mul(al,.6f+.7f*sum2(p.x*120,p.z*120,58));}break;
  case RAM:al=V(.36f,.22f,.085f);le=.3f;break;case LISTA:al=V(.17f,.15f,.13f);break;
  case OBRAZ:{f X=(p.x-KX)/.56f,Y=(p.y-2.35f)/.40f;al=mixv(V(.10f,.13f,.20f),V(.36f,.26f,.22f),ss(.9f,-.1f,Y));f h1=-.05f+.35f*sum2(X*2+3,1,59),h2=-.35f+.22f*sum2(X*3+9,2,59);if(Y<h1)al=V(.16f,.18f,.24f);if(Y<h2)al=V(.42f,.44f,.48f);f sx=(X-.35f),sy=(Y-.45f);if(sx*sx+sy*sy*.5f<.012f)al=V(.62f,.56f,.42f);}break;
  default:al=V(.5f,.5f,.5f);}
 f ao=zakryti(p,n0,.45f);v3 r=add(d,mul(n,-2*dot(d,n)));
 #define SVETLO(vrstva,pos,barva,sila,mek,stiny) {v3 q=add(pos,mul(p,-1));f r2=dot(q,q);f rr=sqrtf(r2);v3 l=mul(q,1/rr);f cp=dot(n,l);f e=0;if(cp>0){f sh=(stiny)?stin(add(p,mul(n0,.015f)),l,rr-.12f,mek):1;e=cp*sh/(r2+.05f)*(sila);}\
   f sp=le>0?powf(maxf(dot(r,l),0),hl2)*le*(sila)/(r2+.05f)*1.5f:0;o[vrstva]=add(o[vrstva],add(mulv(al,mul(barva,e)),mul(barva,sp*ao)));}
 /* ohen: dve svetla, kazde mihota jinak; uvnitr topeniste bez ostrych stinu */
 {v3 a=V(KX-.16f,.42f,KZ-.16f),b=V(KX+.18f,.58f,KZ-.20f);f vn=fabsf(k.x)<.66f&&k.y<.95f&&k.z>-.36f?1:0;v3 co=V(1,.36f,.085f);if(vn){SVETLO(1,a,co,.055f,4,0)SVETLO(2,b,co,.055f,4,0)}else{a.z=b.z=KZ-.80f;SVETLO(1,a,co,.50f,7,1)SVETLO(2,b,co,.50f,7,1)}}
 {v3 a=V(KX-1.25f,1.98f,KZ-.04f);SVETLO(4,a,V(1,.48f,.15f),.050f,6,1)v3 b=V(KX+1.22f,1.96f,KZ-.04f);SVETLO(4,b,V(1,.48f,.15f),.035f,6,1)}
 for(int i=0;i<nz;i++){v3 q=add(z[i].p,mul(p,-1));f r2=dot(q,q);if(r2>5)continue;f rr=sqrtf(r2+1e-5f);f cp=dot(n,q)/rr*.85f+.15f;f e=.0042f*maxf(cp,0)/(r2+.006f)*(1-r2/5);int g=z[i].g&1?5:3;v3 c=bar[z[i].g];o[g]=add(o[g],mulv(al,mul(c,e*ao)));if(le>0){f sp=powf(maxf(dot(r,mul(q,1/rr)),0),hl2*2)*le*.010f/(r2+.02f);o[g]=add(o[g],mul(c,sp));}}
 /* odraz svetla po mistnosti a trocha mesice zleva */
 v3 od=mul(V(.030f,.0150f,.0075f),(.55f+.45f*n.z*-1)*ao*expf(-maxf(fabsf(p.x-1.4f)-1.2f,0)*.55f));o[1]=add(o[1],mulv(al,mul(od,.5f)));o[2]=add(o[2],mulv(al,mul(od,.5f)));
 o[0]=add(o[0],mulv(al,mul(V(.0055f,.0075f,.0125f),(.6f+.4f*maxf(dot(n,nor(V(-.7f,.5f,-.5f))),0))*ao)));}
static void zare(v3 d,f s,v3*o){for(int i=0;i<nz;i++){v3 q=add(z[i].p,mul(oko,-1));f t=dot(q,d);f r2=dot(q,q)-t*t;if(r2>.04f||t>s+.05f)continue;f j=2.4f*ss(.011f*.011f,.005f*.005f,r2)+.10f*expf(-r2*2600)+.018f*expf(-r2*160);int g=z[i].g&1?5:3;o[g]=add(o[g],mul(mixv(bar[z[i].g],V(1,.92f,.8f),.4f*ss(.0001f,0,r2)),j));}}
static f vah[K];static int hot;
static void pripravit(f t){if(!hot){hot=1;jmeno_sceny="krb";AR=W/(f)H;oko=V(0,1.28f,0);
  for(int i=0;i<110;i++){f u=(i+.6f)/110;f y=.50f+u*2.12f;f a=u*PI2*9.5f;f r=(2.75f-y)*.395f+.02f;z[nz].p=V(STR.x+r*cosf(a),y,STR.z+r*sinf(a));z[nz++].g=(i*7)%4;}
  for(int i=0;i<34;i++){f x=-1.40f+2.8f*(i+.5f)/34;f u=(x+1.45f)/2.9f*3;f v=u-floorf(u);z[nz].p=V(KX+x,1.56f-.13f*sinf(v*3.1416f)+.05f*(rnd(i,1,71)-.5f),KZ-.40f-.085f);z[nz++].g=(i*5)%4;}
  z[nz].p=V(STR.x,2.80f,STR.z);z[nz++].g=0;
  for(int i=0;i<62;i++){f u=(i+.5f)/62;f y=.50f+powf(u,1.15f)*1.95f;f a=i*2.39996f;f r=(2.75f-y)*.40f;oz[noz].p=V(STR.x+r*cosf(a),y-.04f,STR.z+r*sinf(a));oz[noz].r=.036f+.022f*rnd(i,2,72);oz[noz++].c=(int)(rnd(i,3,72)*2.99f);}
  nacti_zaklad();}
 f m1=0,m2=0;for(int i=0;i<5;i++){static const int n1[]={5,13,23,37,61},n2[]={7,11,29,41,53};f a=.5f/(1+i*.55f);m1+=a*sinf(PI2*n1[i]*t+i*1.7f);m2+=a*sinf(PI2*n2[i]*t+i*2.9f+1);}
 vah[0]=1;vah[1]=1+.16f*m1;vah[2]=1+.16f*m2;vah[3]=.80f+.22f*sinf(PI2*3*t);vah[5]=.80f-.22f*sinf(PI2*3*t);vah[4]=1+.07f*sinf(PI2*17*t)+.05f*sinf(PI2*31*t+2);}
/* plamen: sum utikajici vzhuru, prolinaji se tri prubehy s ruznym semenem */
static f plamen(f x,f y,f t){f n=0;f s=0;const int C=20;for(int k=0;k<3;k++){f ph=t*C+k/3.f;f fl=floorf(ph);f u=ph-fl;int c=((int)fl%C+C)%C;f w=sinf(u*3.1416f);w*=w;f yy=y*2.7f-u*2.6f;f dx=.30f*(fbm3(x*2.2f+c*3,yy*.8f,c*1.7f+k*9+u*.5f,3,80)-.45f)*ss(0,.6f,y);n+=w*fbm3((x+dx)*5.2f+c*7.3f+k*31,yy,c*2.3f+u*.6f,5,81);s+=w;}return n/s;}
static v3 hor(f x,f y,f t,f sir,f vys,f pos){f u=x/sir;if(fabsf(u)>1.25f||y<-.06f)return V(0,0,0);
 f jaz=plamen(x*.62f+pos*3+9,y*.16f,t);vys*=.30f+1.45f*ss(.26f,.66f,jaz);vys*=1-.55f*u*u;f v=y/vys;if(v>1.35f)return V(0,0,0);
 f n=plamen(x+pos,y*1.15f,t);f tv=1-ss(.45f,1.2f,fabsf(u)+.22f*v);f h=(n*2.5f-.42f)*tv-v*.62f;f a=ss(.0f,.38f,h)*ss(-.06f,.03f,y);f b=ss(.22f,.85f,h);
 return add(mul(V(1,.15f,.014f),a*.55f),add(mul(V(1,.42f,.075f),b*.62f),mul(V(.9f,.62f,.25f),b*b*b*.22f)));}
static void sloupec(int y,f*r,f t){f nx=((KX-oko.x)/KZ)/.46f;for(int x=0;x<W;x++){size_t ix=(size_t)y*W+x;f*q=vr+ix*K*3;v3 c=V(0,0,0);for(int k=0;k<K;k++)c=add(c,mul(V(q[k*3],q[k*3+1],q[k*3+2]),vah[k]));
  f X=((x+.5f)/W*2-1)*AR,Y=1-(y+.5f)/H*2;v3 d=V(X*.46f,Y*.46f-.035f,1);
  /* zadni a predni plamen v rovinach topeniste, zakryje je jen zed */
  for(int k=0;k<2;k++){f zz=k?KZ-.14f:KZ+.06f;f px=d.x*zz-KX,py=oko.y+d.y*zz;if(fabsf(px)<.64f&&py>.08f&&py<1.2f){f dl=hl[ix]*d.z/sqrtf(dot(d,d));f za=ss(zz-.10f,zz+.02f,dl);v3 p1=hor(px+(k?.05f:-.06f),py-.22f,t,k?.40f:.46f,k?.31f:.40f,k*5.f);c=add(c,mul(p1,za*(k?.70f:.62f)));}}
  {f px=d.x*KZ-KX,py=oko.y+d.y*KZ-.42f;f r2=px*px+py*py;c=add(c,mul(V(1,.34f,.07f),(.055f*expf(-r2*5)+.012f*expf(-r2*.9f))*(vah[1]+vah[2])*.5f));}
  /* jiskry */for(int i=0;i<9;i++){f ph=t*(3+i%3)+rnd(i,1,83);int c2=(int)floorf(ph);f u=ph-c2;c2=((c2%(3+i%3))+(3+i%3))%(3+i%3);f jx=-.3f+.6f*rnd(i,c2,84)+.07f*sinf(u*11+i),jy=.28f+u*.62f;f px=d.x*(KZ-.2f)-KX-jx,py=oko.y+d.y*(KZ-.2f)-jy;f e=px*px+py*py;if(e<.0009f)c=add(c,mul(V(1,.42f,.10f),1.6f*expf(-e*160000)*ss(0,.1f,u)*ss(.95f,.5f,u)));}
  /* plaminky svicek */for(int i=0;i<3;i++){f sx=i<2?-1.34f+i*.17f:1.22f,h=i==0?.30f:i==1?.20f:.26f;f zz=KZ-.02f;f px=d.x*zz-KX-sx-.004f*sinf(PI2*(9+i*4)*t)*1.f,py=oko.y+d.y*zz-1.60f-h-.045f;f dl=hl[ix]*d.z/sqrtf(dot(d,d));if(dl<zz-.1f)continue;f w=.013f*(1-ss(-.01f,.045f,py)*.8f);f e=px*px/(w*w)+py*py/(.032f*.032f);c=add(c,mul(V(1,.62f,.22f),1.9f*ss(1.2f,.2f,e)*vah[4]));f r2=px*px+py*py;c=add(c,mul(V(1,.45f,.12f),(.12f*expf(-r2*220)+.02f*expf(-r2*25))*vah[4]));}
  f vx=(x+.5f)/W*2-1,vy=(y+.5f)/H*2-1;f vg=1-.42f*(vx*vx*.7f+vy*vy*.7f);r[x*3]=c.x*vg;r[x*3+1]=c.y*vg;r[x*3+2]=c.z*vg;}}
