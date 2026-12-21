#include "neon.h"
#include <jni.h>
#include <android/log.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl31.h>
#include <sys/system_properties.h>
#include "shader.h"
#define LOG(...) __android_log_print(ANDROID_LOG_INFO,"SamplingLab",__VA_ARGS__)
static bool initialize() {
    EGLDisplay display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if(!eglInitialize(display,nullptr,nullptr)) return false;
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT_KHR,EGL_NONE};
    EGLConfig config;
    EGLint count;
    if(!eglChooseConfig(display,attrs,&config,1,&count)||count!=1) return false;
    EGLint size[]={EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE};
    EGLSurface surface=eglCreatePbufferSurface(display,config,size);
    EGLint version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    EGLContext ctx=eglCreateContext(display,config,EGL_NO_CONTEXT,version);
    if(!eglMakeCurrent(display,surface,surface,ctx)) return false;
    GLuint cs=glCreateShader(GL_COMPUTE_SHADER);
    glShaderSource(cs,1,&shader,nullptr);
    glCompileShader(cs);
    GLint ok=0;
    glGetShaderiv(cs,GL_COMPILE_STATUS,&ok);
    char buf[2048]={};
    if(!ok) {glGetShaderInfoLog(cs,sizeof buf,nullptr,buf);LOG("%s",buf);return false;}
    GLuint program=glCreateProgram();
    glAttachShader(program,cs);glLinkProgram(program);glDeleteShader(cs);
    glGetProgramiv(program,GL_LINK_STATUS,&ok);
    if(!ok) {glGetProgramInfoLog(program,sizeof buf,nullptr,buf);LOG("%s",buf);return false;}
    glUseProgram(program);
    GLuint buffers[2];
    glGenBuffers(2,buffers);
    for(int i=0;i<2;i++){
        glBindBuffer(GL_SHADER_STORAGE_BUFFER,buffers[i]);
        glBufferData(GL_SHADER_STORAGE_BUFFER,768*768*4*(i?3:1),nullptr,GL_DYNAMIC_COPY);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER,i,buffers[i]);
    }
    glBindBuffer(GL_COPY_READ_BUFFER,buffers[1]);
    glBindBuffer(GL_COPY_WRITE_BUFFER,buffers[0]);
    glUniform1i(glGetUniformLocation(program,"expand"),0);
    return glGetError()==GL_NO_ERROR;
}
static bool gpu(JNIEnv* e,jintArray* arrays,bool fit) {
    // Called exclusively from a single dedicated test thread.
    static bool ready=initialize();
    if(!ready) return false;
    static GLint location=[](){ GLint id;glGetIntegerv(GL_CURRENT_PROGRAM,&id);return glGetUniformLocation(id,"expand"); }();
    int count=fit?3:1,n=384*384,src=fit?n:n*4,dst=fit?n*4:n;
    auto in=static_cast<jint*>(glMapBufferRange(GL_COPY_WRITE_BUFFER,0,count*src*4,
        GL_MAP_WRITE_BIT|GL_MAP_INVALIDATE_BUFFER_BIT));
    if(!in) return false;
    for(int i=0;i<count;i++) e->GetIntArrayRegion(arrays[i],0,src,in+i*src);
    if(!glUnmapBuffer(GL_COPY_WRITE_BUFFER)) return false;
    glUniform1i(location,fit);
    glDispatchCompute(fit?48:24,fit?48:24,1);
    glMemoryBarrier(GL_BUFFER_UPDATE_BARRIER_BIT);
    auto out=static_cast<jint*>(glMapBufferRange(GL_COPY_READ_BUFFER,0,count*dst*4,GL_MAP_READ_BIT));
    if(!out) return false;
    for(int i=0;i<count;i++) e->SetIntArrayRegion(arrays[3+i],0,dst,out+i*dst);
    return glUnmapBuffer(GL_COPY_READ_BUFFER)&&glGetError()==GL_NO_ERROR;
}
#define JNI(name) Java_io_github_suzukinatsume_monoiconglass_theme_render_SamplingLab_##name
extern "C" JNIEXPORT jint JNICALL JNI(mode)(JNIEnv*,jobject) {
    char prop[PROP_VALUE_MAX]={};
    __system_property_get("debug.suka.sampler",prop);
    return prop[0]>='1'&&prop[0]<='4'?prop[0]-'0':0;
}
extern "C" JNIEXPORT jboolean JNICALL JNI(runKernel)(JNIEnv* e,jobject,jboolean compute,
    jintArray a,jintArray b,jintArray c,jintArray x,jintArray y,jintArray z) {
    jintArray arrays[]={a,b,c,x,y,z};
    bool fit=b!=nullptr;
    for(int i=0;i<6;i++){
        if(!fit && i%3) continue;
        if(!arrays[i]||e->GetArrayLength(arrays[i])!=((i<3)==fit?384*384:768*768))return false;
    }
    if(compute)return gpu(e,arrays,fit);
    U* ptr[6]={};
    int i=0;
    for(;i<6;i++) if(arrays[i]){
        ptr[i]=static_cast<U*>(e->GetPrimitiveArrayCritical(arrays[i],nullptr));
        if(!ptr[i]) break;
    }
    bool ok=i==6;
    if(ok){
        if(fit) fitNeon(ptr[0],ptr[1],ptr[2],ptr[3],ptr[4],ptr[5],384);
        else halfNeon(ptr[0],ptr[3],384);
    }
    while(i-->0) if(ptr[i]) e->ReleasePrimitiveArrayCritical(arrays[i],ptr[i],i<3?JNI_ABORT:0);
    return ok;
}
