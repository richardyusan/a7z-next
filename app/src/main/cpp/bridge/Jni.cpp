// Jni.cpp : functions for Kotlin object io.github.richardyusan.a7znext.engine.Native

#include "Files.h"
#include "Ops.h"
#include "BenchUi.h"
#include "Settings.h"

#include "../7zip/C/7zVersion.h"
#include "../7zip/CPP/Common/IntToString.h"
#include "../7zip/CPP/Windows/FileDir.h"
#include "../7zip/CPP/Windows/FileName.h"
#include "../7zip/CPP/Windows/PropVariantConv.h"
#include "../7zip/CPP/Windows/System.h"

#include "../7zip/CPP/7zip/UI/Common/ExtractingFilePath.h"
#include "../7zip/CPP/7zip/UI/Common/LoadCodecs.h"
#include "../7zip/CPP/7zip/UI/FileManager/ExtractCallback.h"
#include "../7zip/CPP/7zip/UI/FileManager/LangUtils.h"
#include "../7zip/CPP/7zip/UI/GUI/HashGUI.h"

using namespace NWindows;


extern bool g_Timestamp_Show_UTC;

static const char * const kEngineException = "io/github/richardyusan/a7znext/engine/EngineException";
static const char * const kNativeClass     = "io/github/richardyusan/a7znext/engine/Native";

static void ThrowError(JNIEnv *env, HRESULT res, const UString &message)
{
  if (env->ExceptionCheck())
    return;
  jclass c = env->FindClass(kEngineException);
  if (!c)
    return;
  jmethodID ctor = env->GetMethodID(c, "<init>", "(ILjava/lang/String;)V");
  if (!ctor)
    return;
  jobject e = env->NewObject(c, ctor, (jint)res, U2J(env, message));
  if (e)
    env->Throw((jthrowable)e);
}

static void ThrowError(JNIEnv *env, HRESULT res)
{
  ThrowError(env, res, HResultToMessage(res));
}

// C++ exceptions must not go to Java code

#define JNI_TRY try {
#define JNI_CATCH(ret) } \
  catch(const std::bad_alloc &) { ThrowError(env, E_OUTOFMEMORY); } \
  catch(const char *s) { ThrowError(env, E_FAIL, UString(s)); } \
  catch(const wchar_t *s) { ThrowError(env, E_FAIL, UString(s)); } \
  catch(const UString &s) { ThrowError(env, E_FAIL, s); } \
  catch(...) { ThrowError(env, E_FAIL); } \
  return ret;

static CFolder *F(jlong h) { return (CFolder *)(size_t)h; }
static CUiCallback *Op(jlong h) { return (CUiCallback *)(size_t)h; }
static CBenchmark *B(jlong h) { return (CBenchmark *)(size_t)h; }

static jlong ToHandle(void *p) { return (jlong)(size_t)p; }

static void GetIndices(JNIEnv *env, jintArray a, CRecordVector<UInt32> &v)
{
  v.Clear();
  if (!a)
    return;
  const jsize num = env->GetArrayLength(a);
  if (num == 0)
    return;
  std::vector<jint> temp((size_t)num);
  env->GetIntArrayRegion(a, 0, num, temp.data());
  v.ClearAndReserve((unsigned)num);
  for (jsize i = 0; i < num; i++)
    v.AddInReserved((UInt32)temp[(size_t)i]);
}

static jintArray ToIntArray(JNIEnv *env, const std::vector<jint> &v)
{
  jintArray a = env->NewIntArray((jsize)v.size());
  if (a && !v.empty())
    env->SetIntArrayRegion(a, 0, (jsize)v.size(), v.data());
  return a;
}

static jobjectArray PairsToArray(JNIEnv *env, const CPropNameValPairs &pairs)
{
  UStringVector v;
  FOR_VECTOR (i, pairs)
  {
    v.Add(pairs[i].Name);
    v.Add(pairs[i].Value);
  }
  return U2J(env, v);
}


// ---------- common ----------

static jint N_init(JNIEnv *env, jobject)
{
  JNI_TRY
  return (jint)Ops_Init();
  JNI_CATCH((jint)E_FAIL)
}

static jstring N_version(JNIEnv *env, jobject)
{
  return env->NewStringUTF(MY_VERSION " : " MY_DATE);
}

static void N_setTempDir(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  NFile::NDir::g_TempDirPrefix = us2fs(J2U(env, path));
  JNI_CATCH()
}

static void N_setWorkDir(JNIEnv *env, jobject, jint mode, jstring path)
{
  JNI_TRY
  g_WorkDirMode = mode;
  g_WorkDirPath = us2fs(J2U(env, path));
  JNI_CATCH()
}

static void N_setMemoryLimit(JNIEnv *, jobject, jint limitGB)
{
  g_LimitGB = (UInt32)limitGB;
}

static jint N_getMemoryLimit(JNIEnv *, jobject)
{
  return (jint)g_LimitGB;
}

static jlong N_ramSize(JNIEnv *, jobject)
{
  size_t size = 0;
  if (!NSystem::GetRamSize(size))
    return 0;
  return (jlong)size;
}

static jint N_numThreads(JNIEnv *, jobject)
{
  UInt32 numThreads, numSysThreads;
  Bench_GetNumThreads(numThreads, numSysThreads);
  return (jint)numThreads;
}

static void N_setTimeFormat(JNIEnv *, jobject, jint level, jboolean utc)
{
  g_TimestampLevel = level;
  g_Timestamp_Show_UTC = (utc != JNI_FALSE);
}

static void N_setLang(JNIEnv *env, jobject, jintArray ids, jobjectArray strings, jint numTranslated)
{
  JNI_TRY
  CRecordVector<UInt32> v;
  GetIndices(env, ids, v);
  ClearLangStrings();
  FOR_VECTOR (i, v)
  {
    jstring s = (jstring)env->GetObjectArrayElement(strings, (jsize)i);
    SetLangString(v[i], J2U(env, s), (int)i < numTranslated);
    env->DeleteLocalRef(s);
  }
  JNI_CATCH()
}

static jstring N_errorMessage(JNIEnv *env, jobject, jint code)
{
  JNI_TRY
  return U2J(env, HResultToMessage((HRESULT)code));
  JNI_CATCH(NULL)
}

// name, extensions, additional extensions, flags, time flags, main extension
static jobjectArray N_formats(JNIEnv *env, jobject)
{
  JNI_TRY
  const CCodecs *codecs = Get_Codecs();
  UStringVector v;
  if (codecs)
  FOR_VECTOR (i, codecs->Formats)
  {
    const CArcInfoEx &ai = codecs->Formats[i];
    v.Add(ai.Name);
    UString exts, addExts;
    FOR_VECTOR (k, ai.Exts)
    {
      if (k != 0)
      {
        exts.Add_Space();
        addExts.Add_Space();
      }
      exts += ai.Exts[k].Ext;
      addExts += ai.Exts[k].AddExt.IsEmpty() ? UString("*") : ai.Exts[k].AddExt;
    }
    v.Add(exts);
    v.Add(addExts);
    v.AddNew().Add_UInt32(ai.Flags);
    v.AddNew().Add_UInt32(ai.TimeFlags);
    v.Add(UString(ai.UpdateEnabled ? "1" : "0"));
  }
  return U2J(env, v);
  JNI_CATCH(NULL)
}

static jstring N_correctName(JNIEnv *env, jobject, jstring name)
{
  JNI_TRY
  return U2J(env, Get_Correct_FsFile_Name(J2U(env, name)));
  JNI_CATCH(NULL)
}

static jstring N_formatTime(JNIEnv *env, jobject, jlong millis, jint level)
{
  JNI_TRY
  if (millis == INT64_MIN)
    return env->NewStringUTF("");
  const UInt64 v = ((UInt64)millis + (UInt64)11644473600000) * 10000;
  FILETIME ft;
  ft.dwLowDateTime = (DWORD)v;
  ft.dwHighDateTime = (DWORD)(v >> 32);
  char s[64];
  if (!ConvertUtcFileTimeToString(ft, s, level))
    s[0] = 0;
  return env->NewStringUTF(s);
  JNI_CATCH(NULL)
}


// ---------- folder ----------

static jlong N_folderOpenFs(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  CFolder *f;
  const HRESULT res = Folder_OpenFs(us2fs(J2U(env, path)), &f);
  if (res != S_OK)
    ThrowError(env, res);
  return ToHandle(f);
  JNI_CATCH(0)
}

static void N_folderFree(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  delete F(h);
  JNI_CATCH()
}

static jint N_folderLoad(JNIEnv *env, jobject, jlong h, jboolean flat)
{
  JNI_TRY
  const HRESULT res = F(h)->Load(flat != JNI_FALSE);
  if (res != S_OK)
  {
    ThrowError(env, res);
    return 0;
  }
  return (jint)F(h)->NumItems;
  JNI_CATCH(0)
}

// { String[] names, String[] prefixes, byte[] flags, long[] sizes }
static jobjectArray N_folderItems(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  UStringVector names, prefixes;
  std::vector<jbyte> flags;
  std::vector<jlong> sizes;
  F(h)->GetItems(names, prefixes, flags, sizes);
  jclass c = env->FindClass("java/lang/Object");
  jobjectArray a = env->NewObjectArray(4, c, NULL);
  if (!a)
    return NULL;
  jobjectArray a1 = U2J(env, names);
  if (!a1)
    return NULL;
  env->SetObjectArrayElement(a, 0, a1);
  if (!prefixes.IsEmpty())
  {
    jobjectArray a2 = U2J(env, prefixes);
    if (!a2)
      return NULL;
    env->SetObjectArrayElement(a, 1, a2);
  }
  jbyteArray a3 = env->NewByteArray((jsize)flags.size());
  jlongArray a4 = env->NewLongArray((jsize)sizes.size());
  if (!a3 || !a4)
    return NULL;
  if (!flags.empty())
  {
    env->SetByteArrayRegion(a3, 0, (jsize)flags.size(), flags.data());
    env->SetLongArrayRegion(a4, 0, (jsize)sizes.size(), sizes.data());
  }
  env->SetObjectArrayElement(a, 2, a3);
  env->SetObjectArrayElement(a, 3, a4);
  return a;
  JNI_CATCH(NULL)
}

// { "id", "type", "isRaw", "name" } for each column
static jobjectArray N_folderColumns(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  std::vector<CFolderColumn> columns;
  F(h)->GetColumns(columns);
  UStringVector v;
  for (size_t i = 0; i < columns.size(); i++)
  {
    v.AddNew().Add_UInt32(columns[i].ID);
    v.AddNew().Add_UInt32(columns[i].Type);
    v.Add(UString(columns[i].IsRaw ? "1" : "0"));
    v.Add(columns[i].Name);
  }
  return U2J(env, v);
  JNI_CATCH(NULL)
}

static jobjectArray N_folderTexts(JNIEnv *env, jobject, jlong h, jint index, jintArray propIDs)
{
  JNI_TRY
  std::vector<jint> ids((size_t)env->GetArrayLength(propIDs));
  if (!ids.empty())
    env->GetIntArrayRegion(propIDs, 0, (jsize)ids.size(), ids.data());
  UStringVector v;
  if (!F(h)->GetTexts((UInt32)index, ids, v))
    return NULL;
  return U2J(env, v);
  JNI_CATCH(NULL)
}

/* it returns (indices * propIDs) strings. */
static jobjectArray N_folderTextsMulti(JNIEnv *env, jobject, jlong h, jintArray indices, jintArray propIDs)
{
  JNI_TRY
  std::vector<jint> ids((size_t)env->GetArrayLength(propIDs));
  if (!ids.empty())
    env->GetIntArrayRegion(propIDs, 0, (jsize)ids.size(), ids.data());
  CRecordVector<UInt32> items;
  GetIndices(env, indices, items);
  UStringVector all;
  FOR_VECTOR (i, items)
  {
    UStringVector v;
    if (!F(h)->GetTexts(items[i], ids, v))
      return NULL;
    FOR_VECTOR (k, v)
      all.Add(v[k]);
  }
  return U2J(env, all);
  JNI_CATCH(NULL)
}

static jintArray N_folderSort(JNIEnv *env, jobject, jlong h, jint propID, jboolean ascending)
{
  JNI_TRY
  std::vector<jint> v;
  if (!F(h)->Sort((PROPID)(propID < 0 ? -propID : propID), propID < 0, ascending != JNI_FALSE, v))
    return NULL;
  return ToIntArray(env, v);
  JNI_CATCH(NULL)
}

// { path, type, "readOnly isHash" }
static jobjectArray N_folderInfo(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  UStringVector v;
  v.Add(F(h)->GetPath());
  v.Add(F(h)->GetType());
  v.Add(UString(F(h)->IsReadOnly() ? "1" : "0"));
  v.Add(UString(F(h)->IsHash() ? "1" : "0"));
  return U2J(env, v);
  JNI_CATCH(NULL)
}

static jlong N_folderBind(JNIEnv *env, jobject, jlong h, jint index)
{
  JNI_TRY
  CFolder *f;
  const HRESULT res = F(h)->Bind((UInt32)index, &f);
  if (res != S_OK)
    ThrowError(env, res);
  return ToHandle(f);
  JNI_CATCH(0)
}

static jlong N_folderBindName(JNIEnv *env, jobject, jlong h, jstring name)
{
  JNI_TRY
  CFolder *f;
  const HRESULT res = F(h)->BindName(J2U(env, name), &f);
  if (res != S_OK)
    ThrowError(env, res);
  return ToHandle(f);
  JNI_CATCH(0)
}

static jlong N_folderParent(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  CFolder *f;
  const HRESULT res = F(h)->BindParent(&f);
  if (res != S_OK)
    ThrowError(env, res);
  return ToHandle(f);
  JNI_CATCH(0)
}

static jboolean N_folderWasChanged(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  return F(h)->WasChanged() ? JNI_TRUE : JNI_FALSE;
  JNI_CATCH(JNI_FALSE)
}

static jstring N_folderComment(JNIEnv *env, jobject, jlong h, jint index)
{
  JNI_TRY
  return U2J(env, F(h)->GetComment((UInt32)index));
  JNI_CATCH(NULL)
}

static jobjectArray N_folderProperties(JNIEnv *env, jobject, jlong h, jintArray indices)
{
  JNI_TRY
  CRecordVector<UInt32> v;
  GetIndices(env, indices, v);
  CPropNameValPairs pairs;
  F(h)->GetProperties(v, pairs);
  return PairsToArray(env, pairs);
  JNI_CATCH(NULL)
}

/* path of file for archive that was opened from another archive.
   7-Zip writes new version of archive to that path, if user changes the archive */
static jstring N_folderArcFile(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  if (!F(h)->Arc)
    return NULL;
  return U2J(env, fs2us(F(h)->Arc->FilePath));
  JNI_CATCH(NULL)
}

// it returns true, if archive file was changed after opening
static jboolean N_folderArcWasChanged(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  if (!F(h)->Arc)
    return JNI_FALSE;
  const CArcLink &link = *F(h)->Arc;
  NFile::NFind::CFileInfo fi;
  if (!fi.Find(link.FilePath))
    return JNI_FALSE;
  if (link.IsVirtual
      || fi.Size != link.FileInfo.Size
      || Compare_FiTime(&fi.MTime, &link.FileInfo.MTime) != 0)
    return JNI_TRUE;
  return JNI_FALSE;
  JNI_CATCH(JNI_FALSE)
}

static jstring N_folderPassword(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  if (!F(h)->Arc || !F(h)->Arc->UsePassword)
    return NULL;
  return U2J(env, F(h)->Arc->Password);
  JNI_CATCH(NULL)
}


// ---------- operations ----------

static jlong N_opNew(JNIEnv *env, jobject, jobject listener)
{
  JNI_TRY
  return ToHandle(new CUiCallback(env, listener));
  JNI_CATCH(0)
}

static void N_opFree(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  Op(h)->Free(env);
  delete Op(h);
  JNI_CATCH()
}

static void N_opStop(JNIEnv *, jobject, jlong h) { Op(h)->SetStop(); }
static void N_opPause(JNIEnv *, jobject, jlong h, jboolean pause) { Op(h)->SetPause(pause != JNI_FALSE); }

static jobjectArray N_opPoll(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  UInt64 v[8];
  UString s[3];
  unsigned numMessages = 0;
  if (!Op(h)->Poll(v, s, numMessages))
    return NULL;
  v[7] = numMessages;
  jlong v2[8];
  for (unsigned i = 0; i < 8; i++)
    v2[i] = (jlong)v[i];
  UStringVector strings;
  for (unsigned i = 0; i < 3; i++)
    strings.Add(s[i]);
  jobjectArray a = env->NewObjectArray(2, env->FindClass("java/lang/Object"), NULL);
  jlongArray a1 = env->NewLongArray(8);
  if (!a || !a1)
    return NULL;
  env->SetLongArrayRegion(a1, 0, 8, v2);
  env->SetObjectArrayElement(a, 0, a1);
  env->SetObjectArrayElement(a, 1, U2J(env, strings));
  return a;
  JNI_CATCH(NULL)
}

static jobjectArray N_opLiveMessages(JNIEnv *env, jobject, jlong h, jint start)
{
  JNI_TRY
  UStringVector v;
  Op(h)->GetLiveMessages((unsigned)start, v);
  return U2J(env, v);
  JNI_CATCH(NULL)
}

// { error title, error message, OK title, OK message }
static jobjectArray N_opFinalMessage(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  const CProgressFinalMessage &m = Op(h)->FinalMessage;
  UStringVector v;
  v.Add(m.ErrorMessage.Title);
  v.Add(m.ErrorMessage.Message);
  v.Add(m.OkMessage.Title);
  v.Add(m.OkMessage.Message);
  return U2J(env, v);
  JNI_CATCH(NULL)
}

static jobjectArray N_opMessages(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  return U2J(env, Op(h)->Messages);
  JNI_CATCH(NULL)
}

static jobjectArray N_opPairs(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  return PairsToArray(env, Op(h)->Pairs);
  JNI_CATCH(NULL)
}

/* info[0] : HRESULT
   info[1] : 1, if archive is encrypted */
static jobjectArray N_opOpen(JNIEnv *env, jobject, jlong op, jlong parent, jint index,
    jstring path, jstring type, jstring tempDir)
{
  JNI_TRY
  CFolder *f = NULL;
  COpenRes openRes;
  const HRESULT res = Op_Open(Op(op), F(parent), (UInt32)index, J2U(env, path), J2U(env, type),
      us2fs(J2U(env, tempDir)), &f, openRes);
  const jlong v[3] = { ToHandle(f), (jlong)res, openRes.Encrypted ? 1 : 0 };
  jobjectArray a = env->NewObjectArray(2, env->FindClass("java/lang/Object"), NULL);
  jlongArray a1 = env->NewLongArray(3);
  if (!a || !a1)
  {
    delete f;
    return NULL;
  }
  env->SetLongArrayRegion(a1, 0, 3, v);
  env->SetObjectArrayElement(a, 0, a1);
  env->SetObjectArrayElement(a, 1, U2J(env, openRes.ErrorMessage));
  return a;
  JNI_CATCH(NULL)
}

static jint N_opCopyTo(JNIEnv *env, jobject, jlong op, jlong folder, jintArray indices, jstring path,
    jboolean moveMode, jboolean testMode, jboolean streamMode, jobjectArray hashMethods)
{
  JNI_TRY
  CRecordVector<UInt32> v;
  GetIndices(env, indices, v);
  CCopyOptions o;
  o.Path = J2U(env, path);
  o.MoveMode = (moveMode != JNI_FALSE);
  o.TestMode = (testMode != JNI_FALSE);
  o.StreamMode = (streamMode != JNI_FALSE);
  J2U(env, hashMethods, o.HashMethods);
  return (jint)Op_CopyTo(Op(op), F(folder), v, o);
  JNI_CATCH((jint)E_FAIL)
}

static jint N_opCopyFs(JNIEnv *env, jobject, jlong op, jobjectArray paths, jstring dest, jboolean moveMode)
{
  JNI_TRY
  UStringVector v;
  J2U(env, paths, v);
  return (jint)Op_CopyFs(Op(op), v, J2U(env, dest), moveMode != JNI_FALSE);
  JNI_CATCH((jint)E_FAIL)
}

static jint N_opCopyFrom(JNIEnv *env, jobject, jlong op, jlong folder, jobjectArray paths, jstring prefix, jboolean moveMode)
{
  JNI_TRY
  UStringVector v;
  J2U(env, paths, v);
  return (jint)Op_CopyFrom(Op(op), F(folder), moveMode != JNI_FALSE, J2U(env, prefix), v);
  JNI_CATCH((jint)E_FAIL)
}

static jint N_opFolder(JNIEnv *env, jobject, jlong op, jlong folder, jint type, jintArray indices, jstring name)
{
  JNI_TRY
  CRecordVector<UInt32> v;
  GetIndices(env, indices, v);
  return (jint)Op_Folder(Op(op), F(folder), (EFolderOp)type, v, J2U(env, name));
  JNI_CATCH((jint)E_FAIL)
}

static jint N_opExtract(JNIEnv *env, jobject, jlong op, jobjectArray arcPaths, jstring outDir, jstring type,
    jstring password, jboolean testMode, jint elimDup, jint pathMode, jint overwriteMode, jobjectArray hashMethods)
{
  JNI_TRY
  CExtractParams p;
  J2U(env, arcPaths, p.ArcPaths);
  p.OutDir = J2U(env, outDir);
  p.Type = J2U(env, type);
  p.PasswordIsDefined = (password != NULL);
  p.Password = J2U(env, password);
  p.TestMode = (testMode != JNI_FALSE);
  p.ElimDup = elimDup;
  p.PathMode = pathMode;
  p.OverwriteMode = overwriteMode;
  J2U(env, hashMethods, p.HashMethods);
  return (jint)Op_Extract(Op(op), p);
  JNI_CATCH((jint)E_FAIL)
}

/* ints: update mode, path mode, exact name, open share, delete after,
         symlinks, hardlinks, set archive time, preserve access time */
static jint N_opUpdate(JNIEnv *env, jobject, jlong op, jstring arcPath, jstring type, jobjectArray paths,
    jobjectArray props, jobjectArray volumes, jstring password, jstring sfxModule, jintArray ints)
{
  JNI_TRY
  CUpdateParams p;
  jint v[9];
  if (env->GetArrayLength(ints) != Z7_ARRAY_SIZE(v))
    return (jint)E_INVALIDARG;
  env->GetIntArrayRegion(ints, 0, Z7_ARRAY_SIZE(v), v);
  p.ArcPath = J2U(env, arcPath);
  p.Type = J2U(env, type);
  J2U(env, paths, p.Paths);
  J2U(env, props, p.Props);
  J2U(env, volumes, p.Volumes);
  p.Password = J2U(env, password);
  p.SfxModule = us2fs(J2U(env, sfxModule));
  p.UpdateMode = v[0];
  p.PathMode = v[1];
  p.ExactName = v[2] != 0;
  p.OpenShareForWrite = v[3] != 0;
  p.DeleteAfter = v[4] != 0;
  p.SymLinks = v[5];
  p.HardLinks = v[6];
  p.SetArcMTime = v[7] != 0;
  p.PreserveATime = v[8] != 0;
  return (jint)Op_Update(Op(op), p);
  JNI_CATCH((jint)E_FAIL)
}

static jint N_opHash(JNIEnv *env, jobject, jlong op, jobjectArray paths, jobjectArray methods)
{
  JNI_TRY
  UStringVector v, m;
  J2U(env, paths, v);
  J2U(env, methods, m);
  return (jint)Op_Hash(Op(op), v, m);
  JNI_CATCH((jint)E_FAIL)
}

static jint N_opSplit(JNIEnv *env, jobject, jlong op, jstring path, jstring volBasePath, jlongArray sizes, jlong numVolumes)
{
  JNI_TRY
  CRecordVector<UInt64> v;
  const jsize num = env->GetArrayLength(sizes);
  for (jsize i = 0; i < num; i++)
  {
    jlong val;
    env->GetLongArrayRegion(sizes, i, 1, &val);
    v.Add((UInt64)val);
  }
  return (jint)Op_Split(Op(op), J2U(env, path), J2U(env, volBasePath), v, (UInt64)numVolumes);
  JNI_CATCH((jint)E_FAIL)
}

static jint N_opCombine(JNIEnv *env, jobject, jlong op, jstring dirPrefix, jobjectArray names, jstring outputPath, jlong totalSize)
{
  JNI_TRY
  UStringVector v;
  J2U(env, names, v);
  return (jint)Op_Combine(Op(op), J2U(env, dirPrefix), v, J2U(env, outputPath), (UInt64)totalSize);
  JNI_CATCH((jint)E_FAIL)
}


// ---------- files ----------

static AString J2F(JNIEnv *env, jstring s) { return AString(us2fs(J2U(env, s)).Ptr()); }
static jstring S2J(JNIEnv *env, const std::string &s) { return U2J(env, fs2us(FString(s.c_str()))); }

// { mode, uid, gid, number of links, inode, size, time }
static jlongArray N_fileStat(JNIEnv *env, jobject, jstring path, jboolean followLink)
{
  JNI_TRY
  CFileStat st;
  if (File_Stat(J2F(env, path), followLink != JNI_FALSE, st) != 0)
    return NULL;
  const jlong v[7] = { (jlong)st.Mode, (jlong)st.Uid, (jlong)st.Gid,
      (jlong)st.NumLinks, (jlong)st.INode, (jlong)st.Size, (jlong)st.MTime };
  jlongArray a = env->NewLongArray(7);
  if (a)
    env->SetLongArrayRegion(a, 0, 7, v);
  return a;
  JNI_CATCH(NULL)
}

static jstring N_fileReadLink(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  std::string s;
  if (File_ReadLink(J2F(env, path), s) != 0)
    return NULL;
  return S2J(env, s);
  JNI_CATCH(NULL)
}

static jint N_fileLink(JNIEnv *env, jobject, jstring path, jstring target, jboolean hardLink)
{
  JNI_TRY
  return (jint)File_Link(J2F(env, path), J2F(env, target), hardLink != JNI_FALSE);
  JNI_CATCH(-1)
}

static jint N_fileChmod(JNIEnv *env, jobject, jstring path, jint mode, jboolean recursive, jboolean dirsNeedX)
{
  JNI_TRY
  return (jint)File_Chmod(J2F(env, path), (unsigned)mode, recursive != JNI_FALSE, dirsNeedX != JNI_FALSE);
  JNI_CATCH(-1)
}

static jint N_fileChown(JNIEnv *env, jobject, jstring path, jint uid, jint gid, jboolean recursive)
{
  JNI_TRY
  return (jint)File_Chown(J2F(env, path), (unsigned)uid, (unsigned)gid, recursive != JNI_FALSE);
  JNI_CATCH(-1)
}

static jstring N_fileOwnerName(JNIEnv *env, jobject, jint id, jboolean isGroup)
{
  JNI_TRY
  return S2J(env, File_OwnerName((unsigned)id, isGroup != JNI_FALSE));
  JNI_CATCH(NULL)
}

static jstring N_fileContext(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  return S2J(env, File_SecurityContext(J2F(env, path)));
  JNI_CATCH(NULL)
}

static jint N_fileMkdirs(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  UString s = J2U(env, path);
  NFile::NName::NormalizeDirPathPrefix(s);
  if (NFile::NDir::CreateComplexDir(us2fs(s)))
    return 0;
  return errno != 0 ? errno : EIO;
  JNI_CATCH(-1)
}

static jbyteArray N_fileRead(JNIEnv *env, jobject, jstring path, jlong offset, jint maxSize)
{
  JNI_TRY
  std::vector<char> data;
  const int error = File_Read(J2F(env, path), offset, (size_t)(maxSize < 0 ? 0 : maxSize), data);
  if (error != 0)
  {
    ThrowError(env, HRESULT_FROM_WIN32((DWORD)error));
    return NULL;
  }
  jbyteArray a = env->NewByteArray((jsize)data.size());
  if (a && !data.empty())
    env->SetByteArrayRegion(a, 0, (jsize)data.size(), (const jbyte *)data.data());
  return a;
  JNI_CATCH(NULL)
}

static jint N_fileWrite(JNIEnv *env, jobject, jstring path, jbyteArray data)
{
  JNI_TRY
  const AString name = J2F(env, path);
  const jsize size = env->GetArrayLength(data);
  jbyte *p = env->GetByteArrayElements(data, NULL);
  if (!p)
    return ENOMEM;
  const int error = File_Write(name, p, (size_t)size);
  env->ReleaseByteArrayElements(data, p, JNI_ABORT);
  return error;
  JNI_CATCH(-1)
}

static jint N_fileDelete(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  const FString s = us2fs(J2U(env, path));
  CFileStat st;
  const int error = File_Stat(s, false, st);
  if (error != 0)
    return error == ENOENT ? 0 : error;
  const bool isDir = (st.Mode & 0170000) == 0040000;
  if (isDir ? NFile::NDir::RemoveDirWithSubItems(s) : NFile::NDir::DeleteFileAlways(s))
    return 0;
  return errno != 0 ? errno : EIO;
  JNI_CATCH(-1)
}

// { mount point, "1" - writable / "0" - read-only }
static jobjectArray N_fileMount(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  std::string point;
  const int res = File_IsMountWritable(J2F(env, path), point);
  UStringVector v;
  v.Add(fs2us(FString(point.c_str())));
  v.Add(UString(res == 0 ? "0" : res == 1 ? "1" : ""));
  return U2J(env, v);
  JNI_CATCH(NULL)
}

static jint N_fileRemount(JNIEnv *env, jobject, jstring path, jboolean writable)
{
  JNI_TRY
  std::string point;
  return (jint)File_Remount(J2F(env, path), writable != JNI_FALSE, point);
  JNI_CATCH(-1)
}

// { total, available }
static jlongArray N_fileSpace(JNIEnv *env, jobject, jstring path)
{
  JNI_TRY
  long long total, available;
  if (File_Space(J2F(env, path), total, available) != 0)
    return NULL;
  const jlong v[2] = { (jlong)total, (jlong)available };
  jlongArray a = env->NewLongArray(2);
  if (a)
    env->SetLongArrayRegion(a, 0, 2, v);
  return a;
  JNI_CATCH(NULL)
}


// ---------- benchmark ----------

static jobjectArray N_benchInfo(JNIEnv *env, jobject)
{
  JNI_TRY
  UStringVector v;
  Bench_GetSystemInfo(v);
  return U2J(env, v);
  JNI_CATCH(NULL)
}

static jint N_benchNumSysThreads(JNIEnv *, jobject)
{
  UInt32 numThreads, numSysThreads;
  Bench_GetNumThreads(numThreads, numSysThreads);
  return (jint)numSysThreads;
}

static jlong N_benchMemory(JNIEnv *, jobject, jint numThreads, jlong dict, jboolean totalMode)
{
  return (jlong)GetBenchMemoryUsage((UInt32)numThreads, -1, (UInt64)dict, totalMode != JNI_FALSE);
}

static jlong N_benchNew(JNIEnv *env, jobject, jlong dict, jint numThreads, jint numPasses, jboolean totalMode)
{
  JNI_TRY
  CBenchmark *b = new CBenchmark;
  b->DictSize = (UInt64)dict;
  b->NumThreads = (UInt32)numThreads;
  b->NumPassesLimit = (UInt32)numPasses;
  b->TotalMode = (totalMode != JNI_FALSE);
  return ToHandle(b);
  JNI_CATCH(0)
}

static jint N_benchRun(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  return (jint)B(h)->Run();
  JNI_CATCH((jint)E_FAIL)
}

static void N_benchStop(JNIEnv *, jobject, jlong h) { B(h)->Stop(); }
static void N_benchFree(JNIEnv *, jobject, jlong h) { delete B(h); }

static jobjectArray N_benchPoll(JNIEnv *env, jobject, jlong h)
{
  JNI_TRY
  UStringVector v;
  B(h)->Poll(v);
  return U2J(env, v);
  JNI_CATCH(NULL)
}


#define S  "Ljava/lang/String;"
#define SA "[Ljava/lang/String;"
#define M(name, sig) { (char *)#name, (char *)sig, (void *)N_ ## name }

static const JNINativeMethod g_Methods[] =
{
  M(init, "()I"),
  M(version, "()" S),
  M(setTempDir, "(" S ")V"),
  M(setWorkDir, "(I" S ")V"),
  M(setMemoryLimit, "(I)V"),
  M(getMemoryLimit, "()I"),
  M(ramSize, "()J"),
  M(numThreads, "()I"),
  M(setTimeFormat, "(IZ)V"),
  M(setLang, "([I" SA "I)V"),
  M(errorMessage, "(I)" S),
  M(formats, "()" SA),
  M(correctName, "(" S ")" S),
  M(formatTime, "(JI)" S),

  M(folderOpenFs, "(" S ")J"),
  M(folderFree, "(J)V"),
  M(folderLoad, "(JZ)I"),
  M(folderItems, "(J)[Ljava/lang/Object;"),
  M(folderColumns, "(J)" SA),
  M(folderTexts, "(JI[I)" SA),
  M(folderTextsMulti, "(J[I[I)" SA),
  M(folderSort, "(JIZ)[I"),
  M(folderInfo, "(J)" SA),
  M(folderBind, "(JI)J"),
  M(folderBindName, "(J" S ")J"),
  M(folderParent, "(J)J"),
  M(folderWasChanged, "(J)Z"),
  M(folderComment, "(JI)" S),
  M(folderProperties, "(J[I)" SA),
  M(folderArcFile, "(J)" S),
  M(folderArcWasChanged, "(J)Z"),
  M(folderPassword, "(J)" S),

  M(opNew, "(Lio/github/richardyusan/a7znext/engine/EngineListener;)J"),
  M(opFree, "(J)V"),
  M(opStop, "(J)V"),
  M(opPause, "(JZ)V"),
  M(opPoll, "(J)[Ljava/lang/Object;"),
  M(opLiveMessages, "(JI)" SA),
  M(opFinalMessage, "(J)" SA),
  M(opMessages, "(J)" SA),
  M(opPairs, "(J)" SA),
  M(opOpen, "(JJI" S S S ")[Ljava/lang/Object;"),
  M(opCopyTo, "(JJ[I" S "ZZZ" SA ")I"),
  M(opCopyFs, "(J" SA S "Z)I"),
  M(opCopyFrom, "(JJ" SA S "Z)I"),
  M(opFolder, "(JJI[I" S ")I"),
  M(opExtract, "(J" SA S S S "ZIII" SA ")I"),
  M(opUpdate, "(J" S S SA SA SA S S "[I)I"),
  M(opHash, "(J" SA SA ")I"),
  M(opSplit, "(J" S S "[JJ)I"),
  M(opCombine, "(J" S SA S "J)I"),

  M(fileStat, "(" S "Z)[J"),
  M(fileReadLink, "(" S ")" S),
  M(fileLink, "(" S S "Z)I"),
  M(fileChmod, "(" S "IZZ)I"),
  M(fileChown, "(" S "IIZ)I"),
  M(fileOwnerName, "(IZ)" S),
  M(fileContext, "(" S ")" S),
  M(fileMkdirs, "(" S ")I"),
  M(fileRead, "(" S "JI)[B"),
  M(fileWrite, "(" S "[B)I"),
  M(fileDelete, "(" S ")I"),
  M(fileMount, "(" S ")" SA),
  M(fileRemount, "(" S "Z)I"),
  M(fileSpace, "(" S ")[J"),

  M(benchInfo, "()" SA),
  M(benchNumSysThreads, "()I"),
  M(benchMemory, "(IJZ)J"),
  M(benchNew, "(JIIZ)J"),
  M(benchRun, "(J)I"),
  M(benchStop, "(J)V"),
  M(benchFree, "(J)V"),
  M(benchPoll, "(J)" SA)
};

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *)
{
  g_JavaVM = vm;
  JNIEnv *env;
  if (vm->GetEnv((void **)&env, JNI_VERSION_1_6) != JNI_OK)
    return JNI_ERR;
  if (!CUiCallback::InitIds(env))
    return JNI_ERR;
  jclass c = env->FindClass(kNativeClass);
  if (!c)
    return JNI_ERR;
  if (env->RegisterNatives(c, g_Methods, (jint)Z7_ARRAY_SIZE(g_Methods)) != JNI_OK)
    return JNI_ERR;
  return JNI_VERSION_1_6;
}
