// Folder.h : folder object for Kotlin code. It can be folder in file system or folder in archive.
// The code is based on CPanel class from 7-Zip File Manager.

#ifndef A7Z_FOLDER_H
#define A7Z_FOLDER_H

#include <memory>
#include <mutex>
#include <vector>

#include "Ui.h"

#include "../7zip/CPP/Common/MyCom.h"
#include "../7zip/CPP/Windows/FileFind.h"

#include "../7zip/CPP/7zip/Archive/IArchive.h"
#include "../7zip/CPP/7zip/UI/Agent/Agent.h"
#include "../7zip/CPP/7zip/UI/FileManager/IFolder.h"

/* IFolderFolder code is not for simultaneous calls from different threads.
   Each opened archive has one object, because all folders of archive use the data of archive.
   Each folder of file system has own object. */
struct CFolderSync
{
  std::recursive_mutex Mutex;
  bool IsLocked;       // some operation changes the folder now
  unsigned LockId;
  unsigned NumReaders; // number of operations that read the items now
  unsigned Generation; // it's increased after each change of archive

  CFolderSync(): IsLocked(false), LockId(0), NumReaders(0), Generation(0) {}
};

// Each opened archive has one object. All folders of archive share that object.
struct CArcLink
{
  std::shared_ptr<CFolderSync> Sync;
  bool IsVirtual;      // archive was opened from stream in parent archive
  bool UsePassword;
  UString Password;
  UString VirtualPath; // path for user
  FString FilePath;    // path in file system. It can be path of non-existing file, if (IsVirtual)
  NWindows::NFile::NFind::CFileInfo FileInfo;

  CArcLink(): Sync(new CFolderSync), IsVirtual(false), UsePassword(false) {}
};

namespace NItemFlags
{
  enum
  {
    kDir       = 1 << 0,
    kAltStream = 1 << 1,
    kLink      = 1 << 2,
    kEncrypted = 1 << 3,
    kHidden    = 1 << 4
  };
}

struct CFolderColumn
{
  PROPID ID;
  VARTYPE Type;
  bool IsRaw;
  UString Name;
};

class CFolder
{
  std::shared_ptr<CFolderSync> _sync;
  unsigned _generation;
  // the values from the last call, when folder was not blocked
  UString _path;
  UString _type;
  UStringVector _pathParts; // in archive
  bool _isAltStreamFolder;

  void Init();
  CAgentFolder *GetAgentFolder() const;
  bool IsStale() const { return _generation != _sync->Generation; }
  // the functions must not use the data of folder, if (IsBlocked())
  bool IsBlocked() const { return _sync->IsLocked || IsStale(); }
  void SaveState();
  HRESULT Rebind();
  int CompareItems2(UInt32 a, UInt32 b, PROPID propID, bool isRaw) const;
  int CompareItems(UInt32 a, UInt32 b, PROPID sortID, bool isRaw, bool ascending) const;
  void GetText(UInt32 index, PROPID propID, bool isRaw, UString &s);
public:
  CMyComPtr<IFolderFolder> Folder;
  CMyComPtr<IFolderOperations> Operations;
  CMyComPtr<IFolderCompare> Compare;
  CMyComPtr<IFolderGetItemName> ItemName;
  CMyComPtr<IArchiveGetRawProps> RawProps;
  std::shared_ptr<CArcLink> Arc; // NULL for folder in file system
  UInt32 NumItems;

  CFolder(IFolderFolder *folder, const std::shared_ptr<CArcLink> &arc);

  bool IsArc() const { return Arc != nullptr; }

  // for operation that changes the folder
  class CLock
  {
    CFolder &_f;
    bool _isLocked;
    unsigned _id;
    Z7_CLASS_NO_COPY(CLock)
  public:
    CLock(CFolder &f): _f(f), _isLocked(false), _id(0) {}
    HRESULT Lock();
    ~CLock();
  };

  // for operation that reads the items
  class CReadLock
  {
    CFolder &_f;
    bool _isLocked;
    Z7_CLASS_NO_COPY(CReadLock)
  public:
    CReadLock(CFolder &f): _f(f), _isLocked(false) {}
    HRESULT Lock();
    ~CReadLock();
  };

  HRESULT Load(bool flatMode);
  void GetItems(UStringVector &names, UStringVector &prefixes, std::vector<jbyte> &flags, std::vector<jlong> &sizes);
  bool GetTexts(UInt32 index, const std::vector<jint> &propIDs, UStringVector &texts);
  void GetColumns(std::vector<CFolderColumn> &columns);
  bool Sort(PROPID propID, bool isRaw, bool ascending, std::vector<jint> &indices);

  HRESULT Bind(UInt32 index, CFolder **res);
  HRESULT BindName(const UString &name, CFolder **res);
  HRESULT BindParent(CFolder **res);

  UString GetPath();
  UString GetType();
  UString GetName_NoLock(UInt32 index) const;
  UString GetPrefix_NoLock(UInt32 index) const;
  UInt64 GetSize_NoLock(UInt32 index) const;
  UInt64 GetNumProp_NoLock(UInt32 index, PROPID propID) const;
  bool GetBoolProp_NoLock(UInt32 index, PROPID propID) const;
  UString GetComment(UInt32 index);
  bool IsReadOnly();
  bool IsHash();
  bool WasChanged();
  void GetProperties(const CRecordVector<UInt32> &indices, CPropNameValPairs &pairs);
};

HRESULT Folder_OpenFs(const FString &path, CFolder **res);

// it opens archive. if (inStream == NULL), it opens file (link.FilePath)
HRESULT Folder_OpenArc(CUiCallback *ui, IInStream *inStream, const UString &type,
    const std::shared_ptr<CArcLink> &link, CFolder **res, bool &encrypted, UString &errorMessage);

UString ConvertSizeToString(UInt64 value);
bool IsSizeProp(UINT propID) throw();

extern int g_TimestampLevel;

#endif
