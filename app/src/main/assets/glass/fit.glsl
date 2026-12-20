uvec4 fetch4(ivec4 i) {return uvec4(ioData[i.x],ioData[i.y],ioData[i.z],ioData[i.w]);}
void main() {
    int x=int(gl_GlobalInvocationID.x), y=int(gl_GlobalInvocationID.y);
    int l=max(0,(x-1)/2), r=min(383,(x+1)/2);
    int u=max(0,(y-1)/2)*384, d=min(383,(y+1)/2)*384;
    ivec4 i=ivec4(u+l,u+r,d+l,d+r);
    uint h=1u+2u*uint(x&1), v=1u+2u*uint(y&1);
    uvec4 w=uvec4(h,4u-h,h,4u-h)*uvec4(v,v,4u-v,4u-v);
    uvec4 m=w*fetch4(i+2*M);
    uint s=sum4(m);
    int o=S*y+x;
    color[o]=s==0u?0u:0xff000000u|blend(fetch4(i),m,s);
    field[o]=0xff000000u|blend(fetch4(i+M),w,16u);
    mask[o]=(s+8u)>>4;
}
