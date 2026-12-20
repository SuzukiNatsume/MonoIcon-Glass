// 768px profile, matching GlassTile.raster. All colors are straight ARGB.
uniform int flags;
uniform int kind;
const int FULL=0, DARK_TILE=1, ILLUSTRATION=2, BACKPLATE=3, DARK_INK=4, MULTI=5, SILHOUETTE=6;
bool has(int flag) {return (flags&flag)!=0;}
float sat(float v) {return clamp(v,0.0,1.0);}
vec3 rgb(uint c) {return vec3((c>>16)&255u,(c>>8)&255u,c&255u);}
float largest(vec3 c) {return max(c.x,max(c.y,c.z));}
float chroma(vec3 c) {return largest(c)+largest(-c);}
float gray(vec3 c) {return floor(dot(c,vec3(54,183,19))/256.0);}
vec3 tint(vec3 c,vec3 d,float f) {return floor(c+(d-c)*sat(f)+.5);}
vec4 over(vec4 base, vec3 col, float amount) {
    float a=sat(amount);
    if(a==0.0) return base;
    float sum=a+base.a*(1.0-a)/255.0;
    return vec4(tint(base.rgb,col,a/sum),floor(sum*255.0+.5));
}
float at(int x,int y) {
    if(min(x,y)<0||max(x,y)>=S) return 0.0;
    return float(mask[y*S+x]);
}
float diff(vec3 c,int i) {return largest(abs(c-rgb(color[clamp(i,0,N-1)])));}

// Recover foreground color from the inward normal and derive a soft distance band.
float normalLight(int x,int y,inout int inner) {
    const float total=73695.0;
    float v=float(filtered[inner]);
    if(v==0.0||v==total) return 0.0;
    vec2 g=vec2(float(filtered[y*S+min(S-1,x+4)])-float(filtered[y*S+max(0,x-4)]),
                float(filtered[min(S-1,y+4)*S+x])-float(filtered[max(0,y-4)*S+x]));
    float len=length(g);
    if(len==0.0) return 0.0;
    if(v>=18423.0 && len>=total*.2) {
        vec2 offset=g*((1.0-v/total)*17.0/len);
        ivec2 p=clamp(ivec2(floor(vec2(x,y)+offset+.5)),ivec2(0),ivec2(S-1));
        int j=p.y*S+p.x;
        if(float(filtered[j])>total*.88) inner=j;
    }
    float band=max(0.0,1.0-abs((v-total*.5)*8.0/len)/(768.0/105.0));
    float confidence=min(1.0,len*17.0/(total*6.0));
    return band*band*(3.0-2.0*band)*confidence*(.92+.08*g.y/len);
}

float luminance(vec3 c) {
    float y=gray(c), yn=y/255.0, m=largest(c)/255.0, ch=chroma(c);
    if(kind==FULL) {
        float white=sat((y-195.0)/60.0)*sat((48.0-ch)/48.0);
        return (.03+.82*powerTable[int(y)])*(1.0-white)+.96*white;
    }
    if(kind==BACKPLATE) return has(256)?clamp((160.0-y)/150.0,.55,1.0):clamp((y-120.0)/130.0,.5,1.0);
    if(kind==ILLUSTRATION) return has(64)?sat(.06+.94*yn):sat(.10+.90*(.65*yn+.35*m));
    if(kind==DARK_INK) return ch<45.0?clamp((220.0-y)/140.0,.68,1.0):.45*yn+.55*m;
    if(kind==SILHOUETTE) return 1.0;
    if(has(128)) {
        float p=.45*yn+.55*m;
        float white=sat((y-175.0)/80.0)*sat((55.0-ch)/55.0);
        return (.34+.28*p)*(1.0-white)+(.92+.08*p)*white;
    }
    return clamp(.22+.72*(.48*yn+.52*m)*(1.0-.16*(ch/255.0)),.24,.96);
}

float specular(vec3 c,int i,int x,int y,float a,float luma) {
    vec4 w=min(vec4(float(mask[i])),vec4(at(x,y-5),at(x,y+5),at(x-5,y),at(x+5,y)))/255.0;
    float nearMin=min(min(w.x,w.y),min(w.z,w.w));
    if(nearMin<=.55) return 0.0;
    float farMin=min(min(at(x,y-10),at(x,y+10)),min(at(x-10,y),at(x+10,y)))/255.0;
    float fade=sat((min(nearMin,farMin)-.55)/.4);
    if(fade==0.0) return 0.0;
    vec4 d=vec4(diff(c,i-5*S),diff(c,i+5*S),diff(c,i-5),diff(c,i+5))*w;
    float strength=sat((max(max(d.x,d.y),max(d.z,d.w))-18.0)/96.0);
    float bias=(d.x>=d.y||d.z>=d.w)?1.0:.70;
    float gain=kind==FULL?.22*luma:(has(64)?.72:.54);
    return gain>.02?strength*bias*a*gain*fade:0.0;
}

void main() {
    int x=int(gl_GlobalInvocationID.x), y=int(gl_GlobalInvocationID.y), i=y*S+x;
    float e=distanceField[i], t=(float(y)+.5)/768.0;
    if(coverage[i]==0.0) {stage[i]=0u;return;}
    bool opaque=has(1), light=has(2), retain=has(512), mapLayer=has(1024);
    bool rim=!opaque && kind!=FULL;
    int inner=i;
    float glow=0.0;
    if(rim && mask[i]!=0u) glow=normalLight(x,y,inner);
    uint raw=color[mask[inner]>=245u?inner:i];
    vec3 c=rgb(raw);
    vec4 p=vec4(rgb(plate[i]),float(plate[i]>>24));
    if(opaque && retain) {
        p=vec4(tint(p.rgb,rgb(field[i]),mapLayer?.94*sat((e-1.0)/2.0):.58+.04*(1.0-t)),255);
    } else if(!opaque && retain && mapLayer && e>1.0) {
        vec3 f=rgb(field[i]);
        bool road=gray(f)>205.0 && chroma(f)<32.0;
        p=over(p,road?rgb(0x101822u):rgb(0xdce6f0u),(road?.24:(light?.22:.16))*sat((e-1.0)/2.0));
    } else if(opaque && has(2048) && e>1.2) {
        vec3 screen=p.rgb+c-floor((p.rgb*c+127.0)/255.0);
        p=vec4(tint(p.rgb,screen,(float(raw>>24)/255.0)*sat((e-1.2)/2.2)),255);
    }
    float a=float(mask[i])/255.0;
    if(opaque && has(2048)) a=0.0;
    else if(a<1.0) {
        float shadow=(at(x,y-11)+at(x-11,y-11)+at(x+11,y-11)+at(x,y-22))/1020.0;
        p=over(p,opaque&&has(8)?rgb(field[i]):vec3(0),shadow*(opaque?.12:.38)*(1.0-a));
    }
    if(a>0.0 && opaque) {
        vec3 paint=c;
        if(kind!=FULL) {
            if(retain) {if(!mapLayer) paint=tint(c,vec3(0),.10);}
            else if(kind==DARK_INK && chroma(c)<44.0) paint=tint(vec3(255),rgb(0xc7c7cau),t*t);
            else if(kind==SILHOUETTE && chroma(c)<44.0) paint=tint(vec3(255),rgb(0xd8dce1u),t*t);
        }
        float top=(1.0-at(x,y-5)/255.0)*a;
        p=over(p,tint(paint,vec3(255),top*(has(32)?.02:.06)),a);
    } else if(a>0.0) {
        float luma=luminance(c);
        float density=has(32)||kind==MULTI?luma:.14+.86*luma;
        p=over(p,rgb(ink[y]),a*density*opacity[y]);
        bool relief=(!has(4)||has(8)||has(16))&&!has(32);
        if(relief) p=over(p,rgb(0x101820u),(1.0-at(x,y+15)/255.0)*a*.08);
        float gain=relief?.84:(has(64)?.72:.48);
        float shine=glow*gain*a;
        if(rim && a>.08 && min(x,y)>=5 && max(x,y)<S-5) {
            float ridge=max(0.0,float(mask[i])-min(max(at(x-5,y),at(x+5,y)),max(at(x,y-5),at(x,y+5))))/255.0;
            shine=max(shine,ridge*gain*.65);
        }
        if(inner==i && a>.35 && (has(4)||has(32)||kind==FULL||has(64)))
            shine=max(shine,specular(c,i,x,y,a,luma));
        p=over(p,vec3(255),shine);
    }
    stage[i]=(uint(floor(p.a*coverage[i]+.5))<<24)|(uint(p.r)<<16)|(uint(p.g)<<8)|uint(p.b);
}
