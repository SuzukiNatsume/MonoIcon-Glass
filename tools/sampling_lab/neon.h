#pragma once
#include <arm_neon.h>
#include <cstdint>
using U = uint32_t;
using V = uint32x4_t;
static inline V splat(U a) { return vdupq_n_u32(a); }
struct Quad {
    V a,b,c,d;
    V sum() const { return (a+b)+(c+d); }
    Quad mul(Quad w) const { return {a*w.a,b*w.b,c*w.c,d*w.d}; }
    template<int shift> Quad channel() const {
        return {(a>>shift)&splat(255),(b>>shift)&splat(255),
                (c>>shift)&splat(255),(d>>shift)&splat(255)};
    }
    template<int shift> V average(Quad w, V total) const {
        V numerator = channel<shift>().mul(w).sum() + (total>>1);
        // Numerators are below 2^21. Correct quotient by integer comparison.
        V q = vcvtq_u32_f32(vdivq_f32(vcvtq_f32_u32(numerator),vcvtq_f32_u32(total)));
        q -= vcgtq_u32(q*total,numerator)&splat(1);
        q += vcleq_u32((q+splat(1))*total,numerator)&splat(1);
        return q<<shift;
    }
    V blend(Quad w, V total) const {
        V div = vmaxq_u32(total,splat(1));
        return average<0>(w,div)|average<8>(w,div)|average<16>(w,div);
    }
};
static inline Quad block(const U* p,int stride) {
    auto u=vld2q_u32(p), v=vld2q_u32(p+stride);
    return {u.val[0],u.val[1],v.val[0],v.val[1]};
}
static void halfNeon(const U* p,U* out,int n) {
    for(int y=0;y<n;y++) for(int x=0;x<n;x+=4) {
        Quad pixels=block(p+4*n*y+2*x,2*n);
        auto weights=pixels.channel<24>();
        V sum=weights.sum(), alpha=(sum+splat(2))>>2;
        V result=(alpha<<24)|pixels.blend(weights,sum);
        vst1q_u32(out+y*n+x,result & vcgtq_u32(alpha,splat(0)));
    }
}
// Two adjacent input columns give four alternating 1:3 and 3:1 samples.
// Duplicate edge texels instead of reading beyond the row.
static inline Quad window4(const U* p,int x,int n,int top,int bottom) {
    auto row=[&](int y) -> uint32x4x2_t {
        auto q=p+y*n+x;
        V v;
        if(x==0 || x+2==n) v=V{q[x?-1:0],q[0],q[1],q[x+2==n?1:2]};
        else v=vld1q_u32(q-1);
        return {vzip1q_u32(v,vextq_u32(v,v,1)),vzip1q_u32(vextq_u32(v,v,1),vextq_u32(v,v,2))};
    };
    auto u=row(top),v=row(bottom);
    return {u.val[0],u.val[1],v.val[0],v.val[1]};
}
static void fitNeon(const U* color,const U* field,const U* mask,U* dst,U* bg,U* coverage,int n) {
    for(int y=0;y<2*n;y++) {
        int top=y? (y-1)/2:0,bottom=y==2*n-1?n-1:(y+1)/2;
        V l={1,3,1,3},r={3,1,3,1},u=splat((y&1)?3:1),d=splat(4)-u;
        Quad w={l*u,r*u,l*d,r*d};
        for(int x=0;x<n;x+=2) {
            int i=y*2*n+2*x;
            Quad m=window4(mask,x,n,top,bottom).mul(w);
            V sum=m.sum();
            vst1q_u32(coverage+i,(sum+splat(8))>>4);
            V c=window4(color,x,n,top,bottom).blend(m,sum);
            vst1q_u32(dst+i,(c|splat(0xff000000))&vcgtq_u32(sum,splat(0)));
            V f=window4(field,x,n,top,bottom).blend(w,splat(16));
            vst1q_u32(bg+i,f|splat(0xff000000));
        }
    }
}
