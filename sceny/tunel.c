#include "spol.h"
/* Zelena chodba. Ramy se posunou presne o celou periodu, smycka navazuje. */
static f z0,A;static const f PER=3.0f;
static void pripravit(f t){A=PI2*t;z0=t*PER*6;}
static v3 G={.10f,1.0f,.16f};
static v3 stena(v3 o,v3 d,int lv,f*dal){ /* sestiuhelnikova chodba */
 static const f nx[6]={0,.8660254f,.8660254f,0,-.8660254f,-.8660254f},ny[6]={-1,-.5f,.5f,1,.5f,-.5f};static const f dd[6]={1.25f,2.1f,2.1f,1.6f,2.1f,2.1f};f k=1e9f;int s=0;
 for(int i=0;i<6;i++){f q=nx[i]*d.x+ny[i]*d.y;if(q>1e-5f){f h=(dd[i]-nx[i]*o.x-ny[i]*o.y)/q;if(h<k&&h>1e-4f){k=h;s=i;}}}
 *dal=k;v3 p=add(o,mul(d,k));f z=p.z+z0;f u=s==0||s==3?p.x:(ny[s]*p.x-nx[s]*p.y);f fw=k*k*.0011f+.0015f+k*.0006f; if(!lv)fw*=4;
 f zz=z/PER;f cz=floorf(zz);f fz=(zz-cz-.5f)*PER;f dR=fabsf(fz);int id=((int)cz%6+6)%6;
 f pul=.50f+.50f*sinf(A*2-id*PI2/6*2);pul=.35f+.95f*pul*pul;
 f ram=ss(.040f+fw,.040f-fw*.5f,dR)*cl(.05f/(fw+.05f)*1.2f,0,1);f zar=.055f/(dR*dR*7+.055f);
 /* panely */
 f pz=z/(PER/4);f iz=floorf(pz);f ez=fabsf(pz-iz-.5f)*2;f pu=u*1.5f+.25f;f iu=floorf(pu);f eu=fabsf(pu-iu-.5f)*2;f sp=1-ss(.955f-fw*2,.99f,ez>eu?ez:eu);int ci=(((int)iz)%24+24)%24;f h=rnd(ci,(int)iu+s*17,3);
 v3 m=mul(V(.020f,.026f,.026f),(.35f+.9f*h)*(.25f+.75f*sp));f sv=0;if(h>.90f&&s!=0){f xx=fabsf(pu-iu-.5f),yy=fabsf(pz-iz-.5f);sv=(xx<.30f&&yy<.06f)?1:0;sv*=.45f+.55f*(sinf(A*(1+(int)(h*1e4)%4)+h*90)>-.3f);}
 v3 c=mul(mulv(m,add(mul(G,2.2f*pul*zar),V(.030f,.045f,.048f))),1);c=add(c,mul(G,ram*pul*.75f));c=add(c,mul(V(.6f,1,.65f),ram*ram*pul*.22f));c=add(c,mul(V(.16f,.9f,.45f),sv*.12f));
 if(s==2||s==4){f l=(s==2?u:-u)-.35f;f li=ss(.016f+fw*.5f,.016f-fw*.5f,fabsf(l));c=add(c,mul(G,li*.42f+.006f/(l*l*60+.12f)));}
 f mlh=1-expf(-k*.036f);return mixv(c,V(.0022f,.026f,.0065f),mlh);}
static void sloupec(int y,f*r,f t){f ar=W/(f)H;for(int x=0;x<W;x++){f sx=((x+.5f)/W*2-1)*ar*.62f,sy=(1-(y+.5f)/H*2)*.62f;f rol=.035f*sinf(A);f cx=sx*cosf(rol)-sy*sinf(rol),cy=sx*sinf(rol)+sy*cosf(rol);v3 o=V(.16f*sinf(A),.02f+.07f*sinf(A*2+1),0);v3 d=nor(V(cx+.05f*sinf(A+.6f),cy-.02f,1));f k;v3 c=stena(o,d,1,&k);
  v3 p=add(o,mul(d,k));if(p.y<-1.2499f){v3 dr=V(d.x,-d.y,d.z);f k2;f n=(sum2(p.x*26,(p.z+z0)*26-0*t,5)-.5f)*.006f;dr.x+=n;dr=nor(dr);v3 q=stena(V(p.x,-1.249f,p.z),dr,0,&k2);f fr=.10f+.75f*powf(1-fabsf(d.y),5);c=add(mul(c,1-fr),mul(q,fr));}
  /* svetlo na konci */f e=d.x*d.x+d.y*d.y;c=add(c,mul(V(.16f,.95f,.30f),.055f*expf(-e*45)+.30f*expf(-e*1100)));
  f vx=(x+.5f)/W*2-1,vy=(y+.5f)/H*2-1;f vg=1-.50f*(vx*vx*.6f+vy*vy*.6f);r[x*3]=c.x*vg;r[x*3+1]=c.y*vg;r[x*3+2]=c.z*vg;}}
