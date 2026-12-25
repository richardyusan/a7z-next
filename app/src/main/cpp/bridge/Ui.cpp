// Ui.cpp

#include "Ui.h"

#include <vector>
#include <time.h>

#include "../7zip/CPP/Windows/TimeUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/FormatUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/LangUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/MemDialogRes.h"
#include "../7zip/CPP/7zip/UI/FileManager/PropertyNameRes.h"
#include "../7zip/CPP/7zip/UI/FileManager/resourceGui.h"
#include "../7zip/CPP/7zip/UI/GUI/HashGUI.h"

using namespace NWindows;

JavaVM *g_JavaVM;

CEnvScope::CEnvScope(): _attached(false), Env(NULL)
{
  if (g_JavaVM->GetEnv((void **)&Env, JNI_VERSION_1_6) == JNI_OK)
    return;
  #ifdef __ANDROID__
  if (g_JavaVM->AttachCurrentThread(&Env, NULL) == JNI_OK)
  #else
  if (g_JavaVM->AttachCurrentThread((void **)&Env, NULL) == JNI_OK)
  #endif
    _attached = true;
  else
    Env = NULL;
}

CEnvScope::~CEnvScope()
{
  if (_attached)
    g_JavaVM->DetachCurrentThread();
}

// wchar_t is UTF-32 in Linux, and jchar is UTF-16

UString J2U(JNIEnv *env, jstring s)
{
  UString res;
  if (!s)
    return res;
  const jsize len = env->GetStringLength(s);
  const jchar *p = env->GetStringChars(s, NULL);
  if (!p)
    throw (int)E_OUTOFMEMORY;
  wchar_t *dest = res.GetBuf((unsigned)len + 1);
  unsigned n = 0;
  for (jsize i = 0; i < len; i++)
  {
    UInt32 c = p[i];
    if (c >= 0xd800 && c < 0xdc00 && i + 1 < len)
    {
      const UInt32 c2 = p[i + 1];
      if (c2 >= 0xdc00 && c2 < 0xe000)
      {
        c = 0x10000 + ((c - 0xd800) << 10) + (c2 - 0xdc00);
        i++;
      }
    }
    dest[n++] = (wchar_t)c;
  }
  dest[n] = 0;
  res.ReleaseBuf_SetEnd(n);
  env->ReleaseStringChars(s, p);
  return res;
}

jstring U2J(JNIEnv *env, const wchar_t *s, size_t len)
{
  jchar buf[256];
  std::vector<jchar> v;
  jchar *dest = buf;
  if (len > 128)
  {
    v.resize(len * 2);
    dest = v.data();
  }
  size_t n = 0;
  for (size_t i = 0; i < len; i++)
  {
    const UInt32 c = (UInt32)s[i];
    if (c == 0)
      break;
    if (c < 0x10000)
      dest[n++] = (jchar)c;
    else if (c < 0x110000)
    {
      dest[n++] = (jchar)(0xd800 + ((c - 0x10000) >> 10));
      dest[n++] = (jchar)(0xdc00 + ((c - 0x10000) & 0x3ff));
    }
    else
      dest[n++] = 0xfffd;
  }
  return env->NewString(dest, (jsize)n);
}

void J2U(JNIEnv *env, jobjectArray a, UStringVector &v)
{
  v.Clear();
  if (!a)
    return;
  const jsize num = env->GetArrayLength(a);
  for (jsize i = 0; i < num; i++)
  {
    jstring s = (jstring)env->GetObjectArrayElement(a, i);
    v.Add(J2U(env, s));
    env->DeleteLocalRef(s);
  }
}

static jclass g_StringClass;
static jmethodID g_Password_ID;
static jmethodID g_Overwrite_ID;
static jmethodID g_Memory_ID;

jobjectArray U2J(JNIEnv *env, const UStringVector &v)
{
  jobjectArray a = env->NewObjectArray((jsize)v.Size(), g_StringClass, NULL);
  if (!a)
    return NULL;
  FOR_VECTOR (i, v)
  {
    jstring s = U2J(env, v[i]);
    env->SetObjectArrayElement(a, (jsize)i, s);
    env->DeleteLocalRef(s);
  }
  return a;
}

bool CUiCallback::InitIds(JNIEnv *env)
{
  jclass c = env->FindClass("java/lang/String");
  if (!c)
    return false;
  g_StringClass = (jclass)env->NewGlobalRef(c);
  c = env->FindClass("io/github/richardyusan/a7znext/engine/EngineListener");
  if (!c)
    return false;
  g_Password_ID = env->GetMethodID(c, "askPassword", "()Ljava/lang/String;");
  g_Overwrite_ID = env->GetMethodID(c, "askOverwrite", "(Ljava/lang/String;JJLjava/lang/String;JJZ)I");
  g_Memory_ID = env->GetMethodID(c, "askMemory", "(IILjava/lang/String;Ljava/lang/String;ZZ)I");
  return g_Password_ID && g_Overwrite_ID && g_Memory_ID;
}

CUiCallback::CUiCallback(JNIEnv *env, jobject listener):
    _listener(NULL),
    _sync(NULL),
    _stop(false),
    _pause(false),
    Result(S_OK),
    PasswordIsDefined(false)
{
  if (listener)
    _listener = env->NewGlobalRef(listener);
}

void CUiCallback::Free(JNIEnv *env)
{
  if (_listener)
  {
    env->DeleteGlobalRef(_listener);
    _listener = NULL;
  }
}

CUiCallback::~CUiCallback()
{
}

void CUiCallback::Start(CProgressSync *sync)
{
  std::lock_guard<std::mutex> lock(_mutex);
  _sync = sync;
  sync->Set_Stopped(_stop);
  sync->Set_Paused(_pause);
}

void CUiCallback::Finish(HRESULT res)
{
  std::lock_guard<std::mutex> lock(_mutex);
  Result = res;
  if (_sync)
  {
    Messages = _sync->Messages;
    FinalMessage = _sync->FinalMessage;
    _sync = NULL;
  }
}

void CUiCallback::SetStop()
{
  std::lock_guard<std::mutex> lock(_mutex);
  _stop = true;
  if (_sync)
    _sync->Set_Stopped(true);
}

void CUiCallback::SetPause(bool pause)
{
  std::lock_guard<std::mutex> lock(_mutex);
  _pause = pause;
  if (_sync)
    _sync->Set_Paused(pause);
}

bool CUiCallback::Poll(UInt64 *vals, UString *strings, unsigned &numMessages)
{
  std::lock_guard<std::mutex> lock(_mutex);
  if (!_sync)
    return false;
  NSynchronization::CCriticalSectionLock lock2(_sync->_cs);
  vals[0] = _sync->_totalBytes;
  vals[1] = _sync->_completedBytes;
  vals[2] = _sync->_totalFiles;
  vals[3] = _sync->_curFiles;
  vals[4] = _sync->_inSize;
  vals[5] = _sync->_outSize;
  vals[6] = (_sync->_filesProgressMode ? 1 : 0) | (_sync->_isDir ? 2 : 0);
  strings[0] = _sync->_titleFileName;
  strings[1] = _sync->_status;
  strings[2] = _sync->_filePath;
  numMessages = _sync->Messages.Size();
  return true;
}

void CUiCallback::GetLiveMessages(unsigned start, UStringVector &v)
{
  std::lock_guard<std::mutex> lock(_mutex);
  if (!_sync)
    return;
  NSynchronization::CCriticalSectionLock lock2(_sync->_cs);
  for (unsigned i = start; i < _sync->Messages.Size(); i++)
    v.Add(_sync->Messages[i]);
}

static bool CheckException(JNIEnv *env)
{
  if (!env->ExceptionCheck())
    return false;
  env->ExceptionDescribe();
  env->ExceptionClear();
  return true;
}

bool CUiCallback::AskPassword(UString &password)
{
  CEnvScope scope;
  JNIEnv *env = scope.Env;
  if (!env || !_listener)
    return false;
  jstring s = (jstring)env->CallObjectMethod(_listener, g_Password_ID);
  if (CheckException(env) || !s)
    return false;
  password = J2U(env, s);
  env->DeleteLocalRef(s);
  return true;
}

static jlong FileTime_to_Millis(const FILETIME &ft)
{
  const UInt64 v = (((UInt64)ft.dwHighDateTime) << 32) | ft.dwLowDateTime;
  return (jlong)(v / 10000) - (jlong)11644473600000LL;
}

int CUiCallback::AskOverwrite(const COverwriteDialog &d)
{
  CEnvScope scope;
  JNIEnv *env = scope.Env;
  if (!env || !_listener)
    return IDCANCEL;
  const NOverwriteDialog::CFileInfo &a = d.OldFileInfo;
  const NOverwriteDialog::CFileInfo &b = d.NewFileInfo;
  jstring s1 = U2J(env, a.Path);
  jstring s2 = U2J(env, b.Path);
  const jint res = env->CallIntMethod(_listener, g_Overwrite_ID,
      s1,
      a.Size_IsDefined ? (jlong)a.Size : (jlong)-1,
      a.Time_IsDefined ? FileTime_to_Millis(a.Time) : (jlong)INT64_MIN,
      s2,
      b.Size_IsDefined ? (jlong)b.Size : (jlong)-1,
      b.Time_IsDefined ? FileTime_to_Millis(b.Time) : (jlong)INT64_MIN,
      (jboolean)b.Is_FileSystemFile);
  const bool isError = CheckException(env);
  env->DeleteLocalRef(s1);
  env->DeleteLocalRef(s2);
  if (isError)
    return IDCANCEL;
  switch (res)
  {
    case 0: return IDYES;
    case 1: return IDB_YES_TO_ALL;
    case 2: return IDNO;
    case 3: return IDB_NO_TO_ALL;
    case 4: return IDB_AUTO_RENAME;
  }
  return IDCANCEL;
}

/* result:
     < 0        : cancel
     bits 0-15  : new limit in GB
     bit 16     : save limit
     bit 17     : remember the answer
     bit 18     : skip archive */

int CUiCallback::AskMemory(CMemDialog &d)
{
  CEnvScope scope;
  JNIEnv *env = scope.Env;
  if (!env || !_listener)
    return IDCANCEL;
  jstring s1 = U2J(env, d.ArcPath);
  jstring s2 = U2J(env, d.FilePath);
  const jint res = env->CallIntMethod(_listener, g_Memory_ID,
      (jint)d.Required_GB, (jint)d.Limit_GB, s1, s2, (jboolean)d.TestMode, (jboolean)d.ShowRemember);
  const bool isError = CheckException(env);
  env->DeleteLocalRef(s1);
  env->DeleteLocalRef(s2);
  if (isError || res < 0)
    return IDCANCEL;
  d.Limit_GB = (UInt32)res & 0xffff;
  d.NeedSave = (res & (1 << 16)) != 0;
  d.Remember = (res & (1 << 17)) != 0;
  d.SkipArc = (res & (1 << 18)) != 0;
  return IDCONTINUE;
}


// ---------- dialogs of 7-Zip code ----------

bool g_DisableUserQuestions; // it's used in batch mode of 7-Zip. It's always false here

namespace NWindows {
namespace NDLL {
// all codecs and SFX modules are not in folder of library
FString GetModuleDirPrefix() { return FString(); }
}}

// OverwriteDialog.cpp
void AddSizeValue(UString &s, UInt64 value)
{
  {
    UString sz;
    sz.Add_UInt64(value);
    s += MyFormatNew(IDS_FILE_SIZE, sz);
  }
  if (value >= (1 << 10))
  {
    char c;
          if (value >= ((UInt64)10 << 30)) { value >>= 30; c = 'G'; }
    else  if (value >=         (10 << 20)) { value >>= 20; c = 'M'; }
    else                                   { value >>= 10; c = 'K'; }
    s += " : ";
    s.Add_UInt64(value);
    s.Add_Space();
    s.Add_Char(c);
    s += "iB";
  }
}

// MemDialog.cpp
static void AddSize_GB(UString &s, UInt32 size_GB, UInt32 id)
{
  s.Add_LF();
  s += "    ";
  s.Add_UInt32(size_GB);
  s += " GB : ";
  AddLangString(s, id);
}

void CMemDialog::AddInfoMessage_To_String(UString &s, const UInt32 *ramSize_GB)
{
  AddLangString(s, IDS_MEM_REQUIRES_BIG_MEM);
  AddSize_GB(s, Required_GB, IDS_MEM_REQUIRED_MEM_SIZE);
  AddSize_GB(s, Limit_GB, IDS_MEM_CURRENT_MEM_LIMIT);
  if (ramSize_GB)
    AddSize_GB(s, *ramSize_GB, IDS_MEM_RAM_SIZE);
  if (!FilePath.IsEmpty())
  {
    s.Add_LF();
    s += "File: ";
    s += FilePath;
  }
}

INT_PTR CPasswordDialog::Create(HWND parentWindow)
{
  if (!parentWindow || !((CUiCallback *)parentWindow)->AskPassword(Password))
    return IDCANCEL;
  return IDOK;
}

INT_PTR COverwriteDialog::Create(HWND parent)
{
  if (!parent)
    return IDCANCEL;
  return ((CUiCallback *)parent)->AskOverwrite(*this);
}

INT_PTR CMemDialog::Create(HWND parentWindow)
{
  if (!parentWindow)
    return IDCANCEL;
  return ((CUiCallback *)parentWindow)->AskMemory(*this);
}

void Progress_Start(HWND window, CProgressSync *sync)
{
  if (window)
    ((CUiCallback *)window)->Start(sync);
}

void Progress_Finish(HWND window, HRESULT res)
{
  if (window)
    ((CUiCallback *)window)->Finish(res);
}
