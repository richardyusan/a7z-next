// Ui.h : connection between 7-Zip code and Kotlin code

#ifndef A7Z_UI_H
#define A7Z_UI_H

#include <jni.h>
#include <mutex>

#include "../7zip/CPP/7zip/UI/FileManager/StdAfx.h"

#include "../7zip/CPP/Common/MyString.h"
#include "../7zip/CPP/Common/StringConvert.h"

#include "../7zip/CPP/7zip/UI/Common/Property.h"
#include "../7zip/CPP/7zip/UI/FileManager/PasswordDialog.h"
#include "../7zip/CPP/7zip/UI/FileManager/OverwriteDialog.h"
#include "../7zip/CPP/7zip/UI/FileManager/MemDialog.h"
#include "../7zip/CPP/7zip/UI/FileManager/ProgressDialog2.h"

typedef CObjectVector<CProperty> CPropNameValPairs;

// JNIEnv of current thread. New threads are attached for the time of call.
class CEnvScope
{
  bool _attached;
public:
  JNIEnv *Env;
  CEnvScope();
  ~CEnvScope();
};

extern JavaVM *g_JavaVM;

UString J2U(JNIEnv *env, jstring s);
jstring U2J(JNIEnv *env, const wchar_t *s, size_t len);
inline jstring U2J(JNIEnv *env, const UString &s) { return U2J(env, s, s.Len()); }
void J2U(JNIEnv *env, jobjectArray a, UStringVector &v);
jobjectArray U2J(JNIEnv *env, const UStringVector &v);

/* Operation. It's created for each operation, and it exists longer than progress dialog of 7-Zip code.
   HWND in 7-Zip code is pointer to that object. */

class CUiCallback
{
  jobject _listener;

  std::mutex _mutex;
  CProgressSync *_sync;
  bool _stop;
  bool _pause;

public:
  // results
  HRESULT Result;
  UStringVector Messages;
  CProgressFinalMessage FinalMessage;
  CPropNameValPairs Pairs;
  bool PasswordIsDefined;
  UString Password;

  CUiCallback(JNIEnv *env, jobject listener);
  ~CUiCallback();
  void Free(JNIEnv *env);

  static bool InitIds(JNIEnv *env);

  // CProgressThreadVirt
  void Start(CProgressSync *sync);
  void Finish(HRESULT res);

  // Kotlin
  void SetStop();
  void SetPause(bool pause);
  bool Poll(UInt64 *vals, UString *strings, unsigned &numMessages);

  void GetLiveMessages(unsigned start, UStringVector &v);

  bool AskPassword(UString &password);
  int AskOverwrite(const COverwriteDialog &d);
  int AskMemory(CMemDialog &d);
};

#endif
