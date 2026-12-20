void main() {
    int x=int(gl_GlobalInvocationID.x), y=int(gl_GlobalInvocationID.y);
    int i=2*S*y+2*x;
    uvec4 p=uvec4(stage[i],stage[i+1],stage[i+S],stage[i+S+1]), w=p>>24;
    uint s=sum4(w), a=(s+2u)>>2;
    ioData[384*y+x]=a==0u?0u:(a<<24)|blend(p,w,s);
}
