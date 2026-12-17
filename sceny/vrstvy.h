/* Nehybna kamera: teleso sceny se spocita jednou po svetlech (vrstvy), snimek je jen jejich soucet a to, co se hybe. */
#include "spol.h"
static f *vr; static f *hl; static const char*jmeno_sceny; static f AR;
static f mapa(v3 p,int*m); /* vzdalenost a material */
static void osvetli(v3 p,v3 n,v3 d,int m,f s,v3*o); /* pricte svetlo do vrstev */
static void pozadi(v3 d,v3*o);
static void zare(v3 d,f s,v3*o); /* zarici body pres obraz */
static v3 oko; static v3 paprsek(f x,f y); static int KROKU=420; static f DAL=70;
static inline v3 bod(v3 d,f s){return add(oko,mul(d,s));}
static inline f maxf(f a,f b){return a>b?a:b;} static inline f minf(f a,f b){return a<b?a:b;}
static inline f smin(f a,f b,f k){f h=cl(.5f+.5f*(b-a)/k,0,1);return mix(b,a,h)-k*h*(1-h);}
static inline f kvadr(v3 p,f x,f y,f z){f a=fabsf(p.x)-x,b=fabsf(p.y)-y,c=fabsf(p.z)-z;f A=maxf(a,0),B=maxf(b,0),C=maxf(c,0);return sqrtf(A*A+B*B+C*C)+minf(maxf(a,maxf(b,c)),0);}
static inline f koule(v3 p,f r){return sqrtf(dot(p,p))-r;}
static inline f usecka(v3 p,v3 a,v3 b,f r){v3 q=add(p,mul(a,-1)),u=add(b,mul(a,-1));f h=cl(dot(q,u)/dot(u,u),0,1);v3 w=add(q,mul(u,-h));return sqrtf(dot(w,w))-r;}
static v3 normala(v3 p,f e){int q;f a=mapa(add(p,V(e,-e,-e)),&q),b=mapa(add(p,V(-e,-e,e)),&q),c=mapa(add(p,V(-e,e,-e)),&q),d=mapa(add(p,V(e,e,e)),&q);return nor(V(a-b-c+d,-a-b+c+d,-a+b-c+d));}
static f stin(v3 p,v3 l,f dal,f k){f r=1,t=.04f;int q;for(int i=0;i<40&&t<dal;i++){f h=mapa(add(p,mul(l,t)),&q);if(h<.0015f)return 0;r=minf(r,k*h/t);t+=cl(h,.03f,1.2f);}return cl(r,0,1);}
static f zakryti(v3 p,v3 n,f m){f o=0,v=1;int q;for(int i=1;i<6;i++){f h=m*i*.2f;o+=v*maxf(h-mapa(add(p,mul(n,h)),&q),0)/h;v*=.62f;}return cl(1-o*.48f,0,1);}
static int zrad;static pthread_mutex_t zzm=PTHREAD_MUTEX_INITIALIZER;
static void*zaklad(void*a){for(;;){pthread_mutex_lock(&zzm);int y=zrad++;pthread_mutex_unlock(&zzm);if(y>=H)return 0;
 for(int x=0;x<W;x++){v3 o[K];memset(o,0,sizeof o);f hm=0;
  for(int v=0;v<VZORKU;v++){f jx=(v+.5f)/VZORKU,jy=((v*VZORKU/2+v/2)%VZORKU+.5f)/VZORKU;v3 d=paprsek(((x+jx)/W*2-1)*AR,1-(y+jy)/H*2);f s=.3f;int m=0,zas=0;
   for(int i=0;i<KROKU&&s<DAL;i++){f h=mapa(bod(d,s),&m);if(h<.00022f*s||i==KROKU-1&&h<.01f*s){zas=1;break;}s+=h*.82f;}
   v3 u[K];memset(u,0,sizeof u);if(zas){v3 p=bod(d,s);osvetli(p,normala(p,.0004f*s+.0008f),d,m,s,u);}else{s=1e4f;pozadi(d,u);}
   zare(d,s,u);for(int k=0;k<K;k++)o[k]=add(o[k],mul(V(minf(u[k].x,6),minf(u[k].y,6),minf(u[k].z,6)),1.f/VZORKU));if(v==0||s<hm)hm=s;}
  f*q=vr+((size_t)y*W+x)*K*3;for(int k=0;k<K;k++){q[k*3]=o[k].x;q[k*3+1]=o[k].y;q[k*3+2]=o[k].z;}hl[(size_t)y*W+x]=hm;}}}
static void nacti_zaklad(void){size_t n=(size_t)W*H;vr=malloc(n*K*3*sizeof(f));hl=malloc(n*sizeof(f));char c[99];snprintf(c,99,"casti/%s-%d.zaklad",jmeno_sceny,W);
 FILE*g=fopen(c,"rb");if(g){int ok=fread(vr,sizeof(f)*3*K,n,g)==n&&fread(hl,sizeof(f),n,g)==n;fclose(g);if(ok)return;}
 pthread_t t[2];for(int k=0;k<2;k++)pthread_create(t+k,0,zaklad,0);for(int k=0;k<2;k++)pthread_join(t[k],0);
 g=fopen(c,"wb");if(g){fwrite(vr,sizeof(f)*3*K,n,g);fwrite(hl,sizeof(f),n,g);fclose(g);}}
