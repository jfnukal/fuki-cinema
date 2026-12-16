#include "spol.h"
/* Dest na okne nocniho mesta. Rozmazana svetla vzadu, kapky je lamou vzhuru nohama. */
#define B 150
static struct{f x,y,r,j;v3 c;int s;}b[B];static int hot;static f AR;
static void pripravit(f t){AR=W/(f)H;if(!hot){hot=1;static const f bar[7][3]={{1,.52f,.16f},{1,.62f,.26f},{1,.40f,.10f},{1,.10f,.07f},{.20f,.62f,1},{.16f,.85f,.72f},{1,.86f,.66f}};
 for(int i=0;i<B;i++){f u=rnd(i,1,70);b[i].x=(rnd(i,2,70)*2-1)*AR*1.15f;f h=rnd(i,3,70);b[i].y=i<40?-.18f+.10f*(h-.5f):(i<98?-.08f+powf(h,1.6f)*.85f:-.28f-h*.55f);b[i].r=.045f+.135f*powf(rnd(i,4,70),1.7f);if(i>=40&&i<98)b[i].r*=.62f;
  int k=(int)(u*7);if(k>6)k=6;b[i].c=V(bar[k][0],bar[k][1],bar[k][2]);b[i].j=.05f+.30f*powf(rnd(i,5,70),1.8f);if(i>=98)b[i].j*=.30f;b[i].s=i<14?1:i<22?-1:0;}}}
static v3 poz(f x,f y,f t,f ostr){v3 c=mixv(V(.0022f,.0038f,.0085f),V(.0075f,.0085f,.0155f),expf(-(y+.12f)*(y+.12f)*7));c=add(c,mul(V(.020f,.0095f,.005f),expf(-(y+.2f)*(y+.2f)*18)));
 for(int i=0;i<B;i++){f bx=b[i].x;if(b[i].s){f L=AR*2.6f;bx+=b[i].s*t*L;bx-=L*floorf(bx/L+.5f);}f dx=x-bx,dy=y-b[i].y;f rr=b[i].r*(i>=98?1.f:1);f d2=dx*dx+dy*dy*(i>=98?.16f:1);if(d2>rr*rr*1.7f)continue;f d=sqrtf(d2)/rr;
  f o=ss(1,1-ostr,d)*(.62f+.38f*ss(.55f,.98f,d));f bl=.86f+.14f*sinf(PI2*(t*(2+i%5)+i*.37f));c=add(c,mul(b[i].c,o*b[i].j*bl));}return c;}
/* vraci vysku kapky; gradient se pocita rozdilem */
static f stat(f x,f y,f t,f m,uint32_t s,f hus){f X=x*m,Y=y*m;int i=(int)floorf(X),j=(int)floorf(Y);f a=0;for(int p=-1;p<2;p++)for(int q=-1;q<2;q++){int I=i+p,J=j+q;f h=rnd(I,J,s);if(h<hus)continue;f cx=I+.2f+.6f*rnd(I,J,s+1),cy=J+.2f+.6f*rnd(I,J,s+2);f R=.12f+.36f*powf(rnd(I,J,s+3),2.5f);
  f fz=t*(1+(h>.75f))+rnd(I,J,s+4);fz-=floorf(fz);f zi=ss(0,.035f,fz)*ss(1,.82f,fz);R*=zi;if(R<.02f)continue;f dx=X-cx,dy=(Y-cy)*(.92f);dy*=dy>0?.86f:1;f d=(dx*dx+dy*dy)/(R*R);if(d<1){f v=sqrtf(1-d)*R;if(v>a)a=v;}}return a/m;}
static f teka(f x,f y,f t,f*stopa,f m,uint32_t s){ /* velke kapky stekaji po sloupcich */
 f X=x*m;int i0=(int)floorf(X);f a=0;*stopa=0;for(int I=i0-1;I<=i0+1;I++){if(rnd(I,0,s)<.42f)continue;int n=1+(int)(rnd(I,1,s)*1.99f);f fz=t*n+rnd(I,2,s);f fl=floorf(fz);fz-=fl;int K=((int)fl%n+n)%n;f P=rnd(I,3+K,s);
  f sc=fz*3.2f;f kr=floorf(sc*3);f fr=sc*3-kr;f pos=(kr+ss(.15f,.95f,fr))/3;f cy=1.22f-pos*.82f;cy=cy-.0f; f wob=.10f*sinf(cy*9+P*20)+.05f*sinf(cy*23+P*9);f cx=I+.5f+.5f*(P-.5f)+wob;f R=.115f+.10f*P;
  f dx=X-cx,dy=(y-cy)*m;f e=dy>0?.62f:1.0f;f d=(dx*dx+dy*dy*e*e)/(R*R);if(d<1){f v=sqrtf(1-d)*R*1.1f;if(v>a)a=v;}
  f wy=.10f*sinf(y*9+P*20)+.05f*sinf(y*23+P*9);f ddx=fabsf(X-(I+.5f+.5f*(P-.5f)+wy));if(y>cy){f st=ss(R*.85f,R*.45f,ddx)*ss(1.3f,.0f,(y-cy));if(st>*stopa)*stopa=st;
   /* kapicky ve stope */ f Yk=y*m*3.1f;int J=(int)floorf(Yk);f hh=rnd(I*31+J,K,s+9);if(hh>.45f){f ry=J+.5f,dd=(X-(I+.5f+.5f*(P-.5f)+wy)-.05f*(hh-.7f));f RR=.035f+.05f*(hh-.45f);RR*=ss(1.1f,.1f,y-cy);f ey=(Yk-ry)/3.1f;f q=(dd*dd+ey*ey)/(RR*RR+1e-9f);if(q<1){f v=sqrtf(1-q)*RR;if(v>a)a=v;}}}}
 return a/m;}
static f kap(f x,f y,f t,f*st){f s1,s2;f a=teka(x,y,t,&s1,5.2f,200),b1=teka(x+.37f,y*1.02f,t,&s2,8.3f,300);f s=s1>s2?s1:s2;f c=stat(x,y,t,9,400,.62f),d=stat(x+3,y+1,t,27,500,.66f);f k=1-ss(.1f,.6f,s);c*=k>.5f;d*=k>.5f;f m=a>b1?a:b1;m=m>c?m:c;m=m>d?m:d;*st=s;return m;}
static void sloupec(int y,f*r,f t){f e=1.2f/H;f Y=1-(y+.5f)/H*2;for(int x=0;x<W;x++){f X=((x+.5f)/W*2-1)*AR;f s,q;f h=kap(X,Y,t,&s);v3 c;
  if(h>0){f hx=kap(X+e,Y,t,&q),hy=kap(X,Y+e,t,&q);f gx=cl((hx-h)/e,-3,3),gy=cl((hy-h)/e,-3,3);f g2=gx*gx+gy*gy;v3 n=nor(V(-gx,-gy,1));
    c=poz(X*.55f+n.x*1.05f,Y*.45f+n.y*.62f-.04f,t,.6f);c=mul(add(c,V(.004f,.005f,.008f)),1.75f*(1-.55f*powf(1-n.z,1.3f)));f sp=powf(cl(dot(n,nor(V(-.35f,.75f,.62f))),0,1),60);c=add(c,mul(V(.55f,.60f,.72f),sp*.20f));}
  else{c=poz(X,Y,t,.22f);f ml=1-s*.75f;c=add(mul(c,1-.16f*ml),mul(V(.0022f,.0030f,.0046f),ml));}
  f vx=(x+.5f)/W*2-1,vy=(y+.5f)/H*2-1;f vg=1-.45f*(vx*vx*.6f+vy*vy*.7f);r[x*3]=c.x*vg;r[x*3+1]=c.y*vg;r[x*3+2]=c.z*vg;}}
