#version 310 es
precision highp int;
layout(local_size_x=16,local_size_y=16) in;
layout(std430,binding=0) readonly buffer Source {uint src[];};
layout(std430,binding=1) writeonly buffer Target {uint dst[];};
uniform int expand;
uvec4 fetch4(ivec4 i) {return uvec4(src[i.x],src[i.y],src[i.z],src[i.w]);}
uint sum4(uvec4 a) {return a.x+a.y+a.z+a.w;}
uint blend(uvec4 p,uvec4 w,uint s) {
    if(s==0u) return 0u;
    uint r=(sum4(((p>>16)&255u)*w)+s/2u)/s;
    uint g=(sum4(((p>>8)&255u)*w)+s/2u)/s;
    uint b=(sum4((p&255u)*w)+s/2u)/s;
    return (r<<16)|(g<<8)|b;
}
void main() {
    int x=int(gl_GlobalInvocationID.x),y=int(gl_GlobalInvocationID.y);
    if(expand==0) {
        int i=1536*y+2*x;
        uvec4 p=fetch4(ivec4(i,i+1,i+768,i+769)),w=p>>24;
        uint s=sum4(w),a=(s+2u)>>2;
        dst[384*y+x]=a==0u?0u:(a<<24)|blend(p,w,s);
    } else {
        int l=max(0,(x-1)/2),r=min(383,(x+1)/2);
        int u=max(0,(y-1)/2)*384,d=min(383,(y+1)/2)*384;
        ivec4 i=ivec4(u+l,u+r,d+l,d+r);
        uint h=1u+2u*uint(x&1),v=1u+2u*uint(y&1);
        uvec4 w=uvec4(h,4u-h,h,4u-h)*uvec4(v,v,4u-v,4u-v);
        uvec4 m=w*fetch4(i+294912);
        uint s=sum4(m);
        int o=768*y+x;
        dst[o]=s==0u?0u:0xff000000u|blend(fetch4(i),m,s);
        dst[o+589824]=0xff000000u|blend(fetch4(i+147456),w,16u);
        dst[o+1179648]=(s+8u)>>4;
    }
}
