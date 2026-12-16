#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <pthread.h>
#include <stdint.h>
typedef float f;
static int W=3840,H=2160,N=480; static const f PI2=6.28318530718f;
typedef struct{f x,y,z;} v3;
static inline v3 V(f a,f b,f c){return (v3){a,b,c};}
static inline v3 add(v3 a,v3 b){return V(a.x+b.x,a.y+b.y,a.z+b.z);}
static inline v3 mul(v3 a,f s){return V(a.x*s,a.y*s,a.z*s);}
static inline v3 mulv(v3 a,v3 b){return V(a.x*b.x,a.y*b.y,a.z*b.z);}
static inline f dot(v3 a,v3 b){return a.x*b.x+a.y*b.y+a.z*b.z;}
static inline v3 nor(v3 a){return mul(a,1/sqrtf(dot(a,a)+1e-20f));}
static inline f cl(f x,f a,f b){return x<a?a:x>b?b:x;}
static inline f mix(f a,f b,f t){return a+(b-a)*t;}
static inline v3 mixv(v3 a,v3 b,f t){return V(mix(a.x,b.x,t),mix(a.y,b.y,t),mix(a.z,b.z,t));}
static inline f ss(f a,f b,f x){x=cl((x-a)/(b-a),0,1);return x*x*(3-2*x);}
static inline uint32_t hs(uint32_t x){x^=x>>16;x*=0x7feb352du;x^=x>>15;x*=0x846ca68bu;return x^(x>>16);}
static inline f rnd(uint32_t a,uint32_t b,uint32_t c){return hs(a*73856093u^hs(b*19349663u^hs(c*83492791u+1u)))*(1.f/4294967296.f);}
/* hodnotovy sum 2D a 3D */
static inline f sum2(f x,f y,uint32_t s){f X=floorf(x),Y=floorf(y),u=x-X,v=y-Y;u=u*u*u*(u*(u*6-15)+10);v=v*v*v*(v*(v*6-15)+10);int i=(int)X,j=(int)Y;
 return mix(mix(rnd(i,j,s),rnd(i+1,j,s),u),mix(rnd(i,j+1,s),rnd(i+1,j+1,s),u),v);}
static inline f sum3(f x,f y,f z,uint32_t s){f Z=floorf(z),w=z-Z;w=w*w*(3-2*w);int k=(int)Z;return mix(sum2(x,y,s+k*131u),sum2(x,y,s+(k+1)*131u),w);}
static inline f fbm3(f x,f y,f z,int o,uint32_t s){f a=.5f,r=0;for(int i=0;i<o;i++){r+=a*sum3(x,y,z,s+i*977u);f X=.8f*x-.6f*y,Y=.6f*x+.8f*y;x=X*2.02f+3.1f;y=Y*2.02f+1.7f;z*=1.5f;a*=.5f;}return r;}
static f *obr; /* linearni RGB */
static void sloupec(int y,f *r,f t); /* scena vyplni radek */
static void pripravit(f t);
static int cur,rad; static pthread_mutex_t zm=PTHREAD_MUTEX_INITIALIZER;
static void*prac(void*a){for(;;){pthread_mutex_lock(&zm);int y=rad;rad+=4;pthread_mutex_unlock(&zm);if(y>=H)return 0;for(int k=0;k<4&&y+k<H;k++)sloupec(y+k,obr+(size_t)(y+k)*W*3,cur/(f)N);}}
static inline f aces(f x){x=x<0?0:x;return cl(x*(2.51f*x+.03f)/(x*(2.43f*x+.59f)+.14f),0,1);}
<<<<<<< HEAD
static f zrno=1.6f,expo=EXPO; static uint8_t*ven; static uint8_t gam[4097];
=======
static f zrno=1.6f,expo=2.2f; static uint8_t*ven; static uint8_t gam[4097];
>>>>>>> claude/velka-verze
static f gamf(f x){return powf(x,1/2.2f)*255;}
static f tabg[4097];
static void vystup(int fr){for(int i=0;i<=4096;i++)tabg[i]=gamf(i/4096.f*i/4096.f);
 for(int y=0;y<H;y++){uint32_t s=hs(fr*7919u+y*104729u+1);for(int x=0;x<W;x++){f*p=obr+((size_t)y*W+x)*3;uint8_t*q=ven+((size_t)y*W+x)*3;
  s^=s<<13;s^=s>>17;s^=s<<5;f g=((s&0xffff)/65536.f+(s>>16)/65536.f-1)*zrno;
  for(int c=0;c<3;c++){f v=sqrtf(aces(p[c]*expo))*4096;int i=(int)v;if(i>4095)i=4095;f o=mix(tabg[i],tabg[i+1],v-i)+g+.5f;q[c]=o<0?0:o>255?255:(uint8_t)o;}}}}
int main(int c,char**a){ /* sirka vyska snimku od krok do */
 W=atoi(a[1]);H=atoi(a[2]);N=atoi(a[3]);int od=atoi(a[4]),kr=atoi(a[5]),doo=atoi(a[6]);
 obr=malloc((size_t)W*H*3*sizeof(f));ven=malloc((size_t)W*H*3);
 for(int i=od;i<doo;i+=kr){cur=i;rad=0;pripravit(i/(f)N);pthread_t t[2];for(int k=0;k<2;k++)pthread_create(t+k,0,prac,0);for(int k=0;k<2;k++)pthread_join(t[k],0);vystup(i);fwrite(ven,3,(size_t)W*H,stdout);}
 return 0;}
