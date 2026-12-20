#version 310 es
precision highp float;
precision highp int;
layout(local_size_x=16,local_size_y=16) in;
const int S=768, N=589824, M=147456;
layout(std430,binding=0) buffer Transfer {uint ioData[];};
layout(std430,binding=1) buffer ImageData {uint color[N]; uint field[N]; uint mask[N];};
layout(std430,binding=2) buffer Scratch {uint stage[N]; uint filtered[N];};
layout(std430,binding=3) readonly buffer Geometry {
    uint plate[N]; float distanceField[N]; float coverage[N];
    uint ink[S]; float opacity[S]; float powerTable[256];
};
uint sum4(uvec4 a) {return a.x+a.y+a.z+a.w;}
uint blend(uvec4 p,uvec4 w,uint s) {
    if(s==0u) return 0u;
    uint r=(sum4(((p>>16)&255u)*w)+s/2u)/s;
    uint g=(sum4(((p>>8)&255u)*w)+s/2u)/s;
    uint b=(sum4((p&255u)*w)+s/2u)/s;
    return (r<<16)|(g<<8)|b;
}
