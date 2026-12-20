// Each workgroup loads its 16x16 block plus the eight-texel halo.
uniform int vertical;
shared uint tile[512];
void main() {
    int x=int(gl_GlobalInvocationID.x), y=int(gl_GlobalInvocationID.y);
    int k=int(gl_LocalInvocationIndex);
    for(int j=k;j<512;j+=256) {
        int a=j%32-8, b=j/32;
        int u=int(gl_WorkGroupID.x)*16, v=int(gl_WorkGroupID.y)*16;
        tile[j]=vertical==0 ? mask[(v+b)*S+clamp(u+a,0,S-1)]
                            : stage[clamp(v+a,0,S-1)*S+u+b];
    }
    barrier();
    int start=vertical==0 ? (y%16)*32+x%16 : (x%16)*32+y%16;
    uint total=0u;
    for(int j=0;j<17;j++) total+=tile[start+j];
    if(vertical==0) stage[y*S+x]=total;
    else filtered[y*S+x]=total;
}
