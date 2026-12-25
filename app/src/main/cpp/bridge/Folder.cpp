// Folder.cpp

#include "Folder.h"

#include <algorithm>

#include "../7zip/C/CpuArch.h"

#include "../7zip/CPP/Common/IntToString.h"
#include "../7zip/CPP/Windows/FileName.h"
#include "../7zip/CPP/Windows/PropVariant.h"
#include "../7zip/CPP/Windows/PropVariantConv.h"

#include "../7zip/CPP/7zip/PropID.h"
#include "../7zip/CPP/7zip/UI/Common/ArchiveOpenCallback.h"
#include "../7zip/CPP/7zip/UI/Common/PropIDUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/FSFolder.h"
#include "../7zip/CPP/7zip/UI/FileManager/FormatUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/LangUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/PropertyName.h"
#include "../7zip/CPP/7zip/UI/FileManager/resource.h"
#include "../7zip/CPP/7zip/UI/GUI/ExtractRes.h"

using namespace NWindows;
using namespace NFile;

int g_TimestampLevel = kTimestampPrintLevel_MIN;

// ---------- PanelSort.cpp ----------

int CompareFileNames_ForFolderList(const wchar_t *s1, const wchar_t *s2)
{
  for (;;)
  {
    wchar_t c1 = *s1;
    wchar_t c2 = *s2;
    if ((c1 >= '0' && c1 <= '9') &&
        (c2 >= '0' && c2 <= '9'))
    {
      for (; *s1 == '0'; s1++);
      for (; *s2 == '0'; s2++);
      size_t len1 = 0;
      size_t len2 = 0;
      for (; (s1[len1] >= '0' && s1[len1] <= '9'); len1++);
      for (; (s2[len2] >= '0' && s2[len2] <= '9'); len2++);
      if (len1 < len2) return -1;
      if (len1 > len2) return 1;
      for (; len1 > 0; s1++, s2++, len1--)
      {
        if (*s1 == *s2) continue;
        return (*s1 < *s2) ? -1 : 1;
      }
      c1 = *s1;
      c2 = *s2;
    }
    s1++;
    s2++;
    if (c1 != c2)
    {
      const wchar_t u1 = MyCharUpper(c1);
      const wchar_t u2 = MyCharUpper(c2);
      if (u1 < u2) return -1;
      if (u1 > u2) return 1;
    }
    if (c1 == 0) return 0;
  }
}

static int CompareFileNames_Le16(const Byte *s1, unsigned size1, const Byte *s2, unsigned size2)
{
  size1 &= ~1u;
  size2 &= ~1u;
  for (unsigned i = 0;; i += 2)
  {
    if (i >= size1)
      return (i >= size2) ? 0 : -1;
    if (i >= size2)
      return 1;
    const UInt16 c1 = GetUi16(s1 + i);
    const UInt16 c2 = GetUi16(s2 + i);
    if (c1 == c2)
    {
      if (c1 == 0)
        return 0;
      continue;
    }
    return c1 < c2 ? -1 : 1;
  }
}

static const wchar_t *GetExtensionPtr(const UString &name)
{
  const int dotPos = name.ReverseFind_Dot();
  return name.Ptr(dotPos < 0 ? name.Len() : (unsigned)dotPos);
}

int CFolder::CompareItems2(UInt32 a, UInt32 b, PROPID propID, bool isRaw) const
{
  if (propID == kpidNoProperty)
    return MyCompare(a, b);

  if (isRaw && RawProps)
  {
    // Sha1, Checksum, NtSecurity, NtReparse
    const void *data1;
    const void *data2;
    UInt32 dataSize1, dataSize2, propType1, propType2;
    if (RawProps->GetRawProp(a, propID, &data1, &dataSize1, &propType1) != 0) return 0;
    if (RawProps->GetRawProp(b, propID, &data2, &dataSize2, &propType2) != 0) return 0;
    if (dataSize1 == 0)
      return (dataSize2 == 0) ? 0 : -1;
    if (dataSize2 == 0)
      return 1;
    if (propType1 != NPropDataType::kRaw) return 0;
    if (propType2 != NPropDataType::kRaw) return 0;
    if (propID == kpidNtReparse)
    {
      NFile::CReparseShortInfo r1; r1.Parse((const Byte *)data1, dataSize1);
      NFile::CReparseShortInfo r2; r2.Parse((const Byte *)data2, dataSize2);
      return CompareFileNames_Le16(
          (const Byte *)data1 + r1.Offset, r1.Size,
          (const Byte *)data2 + r2.Offset, r2.Size);
    }
  }

  if (Compare)
    return Compare->CompareItems(a, b, propID, isRaw);

  switch (propID)
  {
    case kpidName:
      return CompareFileNames_ForFolderList(GetName_NoLock(a), GetName_NoLock(b));
    case kpidExtension:
    {
      const UString name1 = GetName_NoLock(a);
      const UString name2 = GetName_NoLock(b);
      return CompareFileNames_ForFolderList(
          GetExtensionPtr(name1),
          GetExtensionPtr(name2));
    }
  }

  NCOM::CPropVariant prop1, prop2;
  Folder->GetProperty(a, propID, &prop1);
  Folder->GetProperty(b, propID, &prop2);
  if (prop1.vt != prop2.vt)
    return MyCompare(prop1.vt, prop2.vt);
  if (prop1.vt == VT_BSTR)
    return MyStringCompareNoCase(prop1.bstrVal, prop2.bstrVal);
  return prop1.Compare(prop2);
}

int CFolder::CompareItems(UInt32 a, UInt32 b, PROPID sortID, bool isRaw, bool ascending) const
{
  PROPID propID = sortID;
  int res = 0;
  for (unsigned iter = 0; iter < 3; iter++)
  {
    res = CompareItems2(a, b, propID, iter == 0 && isRaw);
    if (res)
      break;
    if (propID == kpidName)
    {
      propID = kpidPrefix;
      continue;
    }
    if (iter)
      break;
    propID = kpidName;
  }
  if (res == 0)
    res = MyCompare(a, b);
  return ascending ? res : -res;
}

bool CFolder::Sort(PROPID propID, bool isRaw, bool ascending, std::vector<jint> &indices)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (IsBlocked())
    return false;
  indices.resize(NumItems);
  std::vector<bool> isDir(NumItems);
  for (UInt32 i = 0; i < NumItems; i++)
  {
    indices[i] = (jint)i;
    isDir[i] = GetBoolProp_NoLock(i, kpidIsDir);
  }
  /* std::stable_sort doesn't go out of bounds, if compare function is not strict.
     And the order of items with equal keys is defined here. */
  std::stable_sort(indices.begin(), indices.end(), [&](jint a, jint b)
  {
    const bool isDir1 = isDir[(size_t)a];
    const bool isDir2 = isDir[(size_t)b];
    if (isDir1 != isDir2)
      return isDir1;
    return CompareItems((UInt32)a, (UInt32)b, propID, isRaw, ascending) < 0;
  });
  return true;
}


// ---------- PanelListNotify.cpp ----------

UString ConvertSizeToString(UInt64 val)
{
  char temp[32];
  ConvertUInt64ToString(val, temp);
  const unsigned len = MyStringLen(temp);
  UString s;
  for (unsigned i = 0; i < len; i++)
  {
    if (i != 0 && (len - i) % 3 == 0)
      s.Add_Space();
    s.Add_Char(temp[i]);
  }
  return s;
}

bool IsSizeProp(UINT propID) throw()
{
  switch (propID)
  {
    case kpidSize:
    case kpidPackSize:
    case kpidNumSubDirs:
    case kpidNumSubFiles:
    case kpidOffset:
    case kpidLinks:
    case kpidNumBlocks:
    case kpidNumVolumes:
    case kpidPhySize:
    case kpidHeadersSize:
    case kpidTotalSize:
    case kpidFreeSpace:
    case kpidClusterSize:
    case kpidNumErrors:
    case kpidNumStreams:
    case kpidNumAltStreams:
    case kpidAltStreamsSize:
    case kpidVirtualSize:
    case kpidUnpackSize:
    case kpidTotalPhySize:
    case kpidTailSize:
    case kpidEmbeddedStubSize:
      return true;
  }
  return false;
}

static void AddHex(UString &s, const Byte *data, size_t size, bool upper)
{
  const char *hex = upper ? k_Hex_Upper : k_Hex_Lower;
  for (size_t i = 0; i < size; i++)
  {
    s.Add_Char(hex[data[i] >> 4]);
    s.Add_Char(hex[data[i] & 15]);
  }
}

void CFolder::GetText(UInt32 index, PROPID propID, bool isRaw, UString &s)
{
  s.Empty();
  if (isRaw)
  {
    if (!RawProps)
      return;
    const void *data;
    UInt32 dataSize;
    UInt32 propType;
    if (RawProps->GetRawProp(index, propID, &data, &dataSize, &propType) != S_OK || dataSize == 0)
      return;
    if (propID == kpidNtReparse)
    {
      ConvertNtReparseToString((const Byte *)data, dataSize, s);
      if (!s.IsEmpty())
        return;
    }
    else if (propID == kpidNtSecure)
    {
      AString s2;
      ConvertNtSecureToString((const Byte *)data, dataSize, s2);
      s = s2.Ptr();
      if (!s.IsEmpty())
        return;
    }
    if (dataSize > 64)
    {
      s = "data:";
      s.Add_UInt32(dataSize);
    }
    else
      AddHex(s, (const Byte *)data, dataSize,
          dataSize <= 8 && (propID == kpidCRC || propID == kpidChecksum));
    return;
  }

  NCOM::CPropVariant prop;
  if (Folder->GetProperty(index, propID, &prop) != S_OK)
  {
    s = "Error: ";
    return;
  }
  if ((prop.vt == VT_UI8 || prop.vt == VT_UI4 || prop.vt == VT_UI2) && IsSizeProp(propID))
  {
    UInt64 v = 0;
    ConvertPropVariantToUInt64(prop, v);
    s = ConvertSizeToString(v);
  }
  else if (prop.vt == VT_BSTR)
  {
    s = prop.bstrVal;
    s.Replace(L'\n', L' ');
    s.Replace(L'\r', L' ');
  }
  else
  {
    char temp[128];
    ConvertPropertyToShortString2(temp, prop, propID, g_TimestampLevel);
    s = temp;
  }
}

bool CFolder::GetTexts(UInt32 index, const std::vector<jint> &propIDs, UStringVector &texts)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (IsBlocked() || index >= NumItems)
    return false;
  UString s;
  for (size_t i = 0; i < propIDs.size(); i++)
  {
    const jint v = propIDs[i];
    // negative value means raw property
    GetText(index, (PROPID)(v < 0 ? -v : v), v < 0, s);
    texts.Add(s);
  }
  return true;
}


// ---------- Items ----------

static HRESULT CreateFsFolder(const FString &path, CMyComPtr<IFolderFolder> &folder)
{
  NFsFolder::CFSFolder *spec = new NFsFolder::CFSFolder;
  folder = spec;
  FString s = path;
  NName::NormalizeDirPathPrefix(s);
  return spec->Init(s);
}

CFolder::CFolder(IFolderFolder *folder, const std::shared_ptr<CArcLink> &arc):
    _sync(arc ? arc->Sync : std::make_shared<CFolderSync>()),
    _isAltStreamFolder(false),
    Folder(folder),
    Arc(arc),
    NumItems(0)
{
  _generation = _sync->Generation;
  Init();
  if (!_sync->IsLocked)
    SaveState();
}

void CFolder::Init()
{
  Operations.Release();
  Compare.Release();
  ItemName.Release();
  RawProps.Release();
  Folder.QueryInterface(IID_IFolderOperations, &Operations);
  Folder.QueryInterface(IID_IFolderCompare, &Compare);
  Folder.QueryInterface(IID_IFolderGetItemName, &ItemName);
  Folder.QueryInterface(IID_IArchiveGetRawProps, &RawProps);
}

CAgentFolder *CFolder::GetAgentFolder() const
{
  CAgentFolder *res = NULL;
  CMyComPtr<IArchiveFolderInternal> folderInternal;
  Folder.QueryInterface(IID_IArchiveFolderInternal, &folderInternal);
  if (folderInternal && folderInternal->GetAgentFolder(&res) != S_OK)
    return NULL;
  return res;
}

static UString GetFolderString(IFolderFolder *folder, PROPID propID)
{
  NCOM::CPropVariant prop;
  if (folder->GetFolderProperty(propID, &prop) == S_OK && prop.vt == VT_BSTR)
    return prop.bstrVal;
  return UString();
}

void CFolder::SaveState()
{
  _path = GetFolderString(Folder, kpidPath);
  _type = GetFolderString(Folder, kpidType);
  CAgentFolder *f = GetAgentFolder();
  if (f)
    f->GetPathParts(_pathParts, _isAltStreamFolder);
}

/* Another folder object changed the archive, and the proxy objects of agent were deleted.
   So we open the folder with same path again. */
HRESULT CFolder::Rebind()
{
  CAgentFolder *f = GetAgentFolder();
  if (!f)
    return E_FAIL;
  CAgent *agent = f->_agentSpec;
  if (!agent->_proxy && !agent->_proxy2)
    return E_FAIL; // the archive was not opened again after changes
  CMyComPtr<IFolderFolder> folder;
  RINOK(f->_agent->BindToRootFolder(&folder))
  FOR_VECTOR (i, _pathParts)
  {
    CMyComPtr<IFolderFolder> next;
    if (_isAltStreamFolder && i + 1 == _pathParts.Size())
    {
      CMyComPtr<IFolderAltStreams> altStreams;
      folder.QueryInterface(IID_IFolderAltStreams, &altStreams);
      if (altStreams)
        altStreams->BindToAltStreams(_pathParts[i], &next);
    }
    else
      folder->BindToFolder(_pathParts[i], &next);
    if (!next)
      break; // the folder was deleted. So we use parent folder
    folder = next;
  }
  Folder = folder;
  Init();
  _generation = _sync->Generation;
  SaveState();
  return S_OK;
}

// EBUSY
static const HRESULT k_Folder_IsBusy = HRESULT_FROM_WIN32(EBUSY);

HRESULT CFolder::CLock::Lock()
{
  std::lock_guard<std::recursive_mutex> lock(_f._sync->Mutex);
  if (_f._sync->IsLocked || (_f.IsArc() && _f._sync->NumReaders != 0))
    return k_Folder_IsBusy;
  if (_f.IsStale())
    return E_FAIL;
  _f._sync->IsLocked = true;
  _id = ++_f._sync->LockId;
  _isLocked = true;
  return S_OK;
}

CFolder::CLock::~CLock()
{
  if (!_isLocked)
    return;
  std::lock_guard<std::recursive_mutex> lock(_f._sync->Mutex);
  if (_f._sync->LockId != _id)
    return;
  _f._sync->IsLocked = false;
  if (!_f.IsArc())
    return;
  // the another folders of archive must be opened again
  _f._sync->Generation++;
  const CAgentFolder *f = _f.GetAgentFolder();
  if (f
      && (f->_proxy || f->_proxy2)
      && f->_proxy  == f->_agentSpec->_proxy
      && f->_proxy2 == f->_agentSpec->_proxy2)
  {
    _f._generation = _f._sync->Generation;
    _f.SaveState();
  }
}

HRESULT CFolder::CReadLock::Lock()
{
  std::lock_guard<std::recursive_mutex> lock(_f._sync->Mutex);
  if (_f._sync->IsLocked)
    return k_Folder_IsBusy;
  if (_f.IsStale())
    return E_FAIL;
  _f._sync->NumReaders++;
  _isLocked = true;
  return S_OK;
}

CFolder::CReadLock::~CReadLock()
{
  if (!_isLocked)
    return;
  std::lock_guard<std::recursive_mutex> lock(_f._sync->Mutex);
  _f._sync->NumReaders--;
}

HRESULT CFolder::Load(bool flatMode)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (_sync->IsLocked)
  {
    if (IsArc())
      return k_Folder_IsBusy;
    // the operation in background thread uses old object of folder. So we can use new object here.
    CMyComPtr<IFolderFolder> folder;
    RINOK(CreateFsFolder(us2fs(_path), folder))
    Folder = folder;
    Init();
    _sync->IsLocked = false;
    _sync->LockId++;
  }
  NumItems = 0;
  if (IsStale())
  {
    RINOK(Rebind())
  }
  {
    CMyComPtr<IFolderSetFlatMode> setFlat;
    Folder.QueryInterface(IID_IFolderSetFlatMode, &setFlat);
    if (setFlat)
    {
      RINOK(setFlat->SetFlatMode(BoolToInt(flatMode)))
    }
  }
  RINOK(Folder->LoadItems())
  return Folder->GetNumberOfItems(&NumItems);
}

UString CFolder::GetName_NoLock(UInt32 index) const
{
  if (ItemName)
  {
    const wchar_t *name = NULL;
    unsigned len = 0;
    if (ItemName->GetItemName(index, &name, &len) == S_OK && name)
      return name;
  }
  NCOM::CPropVariant prop;
  if (Folder->GetProperty(index, kpidName, &prop) == S_OK && prop.vt == VT_BSTR)
    return prop.bstrVal;
  return UString();
}

UString CFolder::GetPrefix_NoLock(UInt32 index) const
{
  if (ItemName)
  {
    const wchar_t *name = NULL;
    unsigned len = 0;
    if (ItemName->GetItemPrefix(index, &name, &len) == S_OK && name)
      return name;
  }
  NCOM::CPropVariant prop;
  if (Folder->GetProperty(index, kpidPrefix, &prop) == S_OK && prop.vt == VT_BSTR)
    return prop.bstrVal;
  return UString();
}

UInt64 CFolder::GetNumProp_NoLock(UInt32 index, PROPID propID) const
{
  NCOM::CPropVariant prop;
  UInt64 val = 0;
  if (Folder->GetProperty(index, propID, &prop) == S_OK)
    if (!ConvertPropVariantToUInt64(prop, val))
      val = 0;
  return val;
}

UInt64 CFolder::GetSize_NoLock(UInt32 index) const
{
  return GetNumProp_NoLock(index, kpidSize);
}

bool CFolder::GetBoolProp_NoLock(UInt32 index, PROPID propID) const
{
  NCOM::CPropVariant prop;
  if (Folder->GetProperty(index, propID, &prop) != S_OK)
    return false;
  return prop.vt == VT_BOOL && VARIANT_BOOLToBool(prop.boolVal);
}

UString CFolder::GetComment(UInt32 index)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  UString s;
  if (IsBlocked() || index >= NumItems)
    return s;
  NCOM::CPropVariant prop;
  if (Folder->GetProperty(index, kpidComment, &prop) == S_OK && prop.vt == VT_BSTR)
    s = prop.bstrVal;
  return s;
}

void CFolder::GetItems(UStringVector &names, UStringVector &prefixes, std::vector<jbyte> &flags, std::vector<jlong> &sizes)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (IsBlocked())
    return;
  names.ClearAndReserve(NumItems);
  flags.reserve(NumItems);
  sizes.reserve(NumItems);
  bool thereArePrefixes = false;
  UString prefix;
  for (UInt32 i = 0; i < NumItems; i++)
  {
    names.Add(GetName_NoLock(i));
    prefix = GetPrefix_NoLock(i);
    if (!prefix.IsEmpty() && !thereArePrefixes)
    {
      thereArePrefixes = true;
      while (prefixes.Size() < i)
        prefixes.AddNew();
    }
    if (thereArePrefixes)
      prefixes.Add(prefix);

    unsigned f = 0;
    if (GetBoolProp_NoLock(i, kpidIsDir))       f |= NItemFlags::kDir;
    if (IsArc())
    {
      if (GetBoolProp_NoLock(i, kpidIsAltStream)) f |= NItemFlags::kAltStream;
      if (GetBoolProp_NoLock(i, kpidEncrypted))   f |= NItemFlags::kEncrypted;
    }
    {
      NCOM::CPropVariant prop;
      if (Folder->GetProperty(i, kpidAttrib, &prop) == S_OK && prop.vt == VT_UI4)
      {
        const UInt32 a = prop.ulVal;
        if ((a & FILE_ATTRIBUTE_REPARSE_POINT)
            || ((a & FILE_ATTRIBUTE_UNIX_EXTENSION) && MY_LIN_S_ISLNK(a >> 16)))
          f |= NItemFlags::kLink;
        if (a & FILE_ATTRIBUTE_HIDDEN)
          f |= NItemFlags::kHidden;
      }
      if (IsArc() && !(f & NItemFlags::kLink))
      {
        NCOM::CPropVariant prop2;
        if (Folder->GetProperty(i, kpidPosixAttrib, &prop2) == S_OK
            && prop2.vt == VT_UI4 && MY_LIN_S_ISLNK(prop2.ulVal))
          f |= NItemFlags::kLink;
      }
    }
    if (names.Back()[0] == '.')
      f |= NItemFlags::kHidden;
    flags.push_back((jbyte)f);
    sizes.push_back((jlong)GetSize_NoLock(i));
  }
}

void CFolder::GetColumns(std::vector<CFolderColumn> &columns)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (IsBlocked())
    return;
  UInt32 numProps = 0;
  if (Folder->GetNumberOfProperties(&numProps) != S_OK)
    return;
  for (UInt32 i = 0; i < numProps; i++)
  {
    CMyComBSTR name;
    PROPID propID;
    VARTYPE varType;
    if (Folder->GetPropertyInfo(i, &name, &propID, &varType) != S_OK)
      continue;
    if (propID == kpidIsDir)
      continue;
    CFolderColumn c;
    c.ID = propID;
    c.Type = varType;
    c.IsRaw = false;
    c.Name = GetNameOfProperty(propID, name);
    columns.push_back(c);
  }
  if (RawProps)
  {
    if (RawProps->GetNumRawProps(&numProps) != S_OK)
      return;
    for (UInt32 i = 0; i < numProps; i++)
    {
      CMyComBSTR name;
      PROPID propID;
      if (RawProps->GetRawPropInfo(i, &name, &propID) != S_OK)
        continue;
      CFolderColumn c;
      c.ID = propID;
      c.Type = VT_EMPTY;
      c.IsRaw = true;
      c.Name = GetNameOfProperty(propID, name);
      columns.push_back(c);
    }
  }
}

HRESULT CFolder::Bind(UInt32 index, CFolder **res)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  *res = NULL;
  if (IsBlocked() || index >= NumItems)
    return E_INVALIDARG;
  CMyComPtr<IFolderFolder> f;
  RINOK(Folder->BindToFolder(index, &f))
  if (!f)
    return E_FAIL;
  *res = new CFolder(f, Arc);
  return S_OK;
}

HRESULT CFolder::BindName(const UString &name, CFolder **res)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  *res = NULL;
  if (IsBlocked())
    return E_FAIL;
  CMyComPtr<IFolderFolder> f;
  RINOK(Folder->BindToFolder(name, &f))
  if (!f)
    return E_FAIL;
  *res = new CFolder(f, Arc);
  return S_OK;
}

HRESULT CFolder::BindParent(CFolder **res)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  *res = NULL;
  if (IsBlocked())
    return E_FAIL;
  CMyComPtr<IFolderFolder> f;
  RINOK(Folder->BindToParentFolder(&f))
  if (f)
    *res = new CFolder(f, Arc);
  return S_OK;
}

UString CFolder::GetPath()
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (!IsBlocked())
    _path = GetFolderString(Folder, kpidPath);
  return _path;
}

UString CFolder::GetType()
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  return _type;
}

bool CFolder::IsReadOnly()
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (!Operations || IsBlocked())
    return true;
  NCOM::CPropVariant prop;
  if (Folder->GetFolderProperty(kpidReadOnly, &prop) == S_OK)
    if (prop.vt == VT_BOOL)
      return VARIANT_BOOLToBool(prop.boolVal);
  return false;
}

bool CFolder::IsHash()
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (IsBlocked())
    return false;
  NCOM::CPropVariant prop;
  if (Folder->GetFolderProperty(kpidIsHash, &prop) == S_OK)
    if (prop.vt == VT_BOOL)
      return VARIANT_BOOLToBool(prop.boolVal);
  return false;
}

bool CFolder::WasChanged()
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (IsBlocked())
    return false;
  CMyComPtr<IFolderWasChanged> w;
  Folder.QueryInterface(IID_IFolderWasChanged, &w);
  if (!w)
    return false;
  Int32 res = 0;
  return w->WasChanged(&res) == S_OK && res != 0;
}


// ---------- Properties : PanelMenu.cpp ----------

static const char * const kSeparator = "------------------------";
static const char * const kSeparatorSmall = "----------------";

UString GetOpenArcErrorMessage(UInt32 errorFlags);

static void AddPair(CPropNameValPairs &pairs, const UString &name, const UString &val)
{
  CProperty &p = pairs.AddNew();
  p.Name = name;
  p.Value = val;
}

static void AddSeparator(CPropNameValPairs &pairs)
{
  AddPair(pairs, UString(kSeparator), UString());
}

static void AddPropertyString(PROPID propID, const wchar_t *nameBSTR,
    const NCOM::CPropVariant &prop, CPropNameValPairs &pairs)
{
  if (prop.vt == VT_EMPTY)
    return;
  UString val;
  if (propID == kpidErrorFlags ||
      propID == kpidWarningFlags)
  {
    const UInt32 flags = GetOpenArcErrorFlags(prop);
    if (flags == 0)
      return;
    val = GetOpenArcErrorMessage(flags);
  }
  if (val.IsEmpty())
  {
    if ((prop.vt == VT_UI8 || prop.vt == VT_UI4 || prop.vt == VT_UI2) && IsSizeProp(propID))
    {
      UInt64 v = 0;
      ConvertPropVariantToUInt64(prop, v);
      val = ConvertSizeToString(v);
    }
    else
      ConvertPropertyToString2(val, prop, propID, 9); // we send 9 - is ns precision
  }
  if (val.IsEmpty())
    return;
  if (propID == kpidErrorType)
    AddPair(pairs, UString("Open WARNING:"), UString("Cannot open the file as expected archive type"));
  AddPair(pairs, GetNameOfProperty(propID, nameBSTR), val);
}

static void AddPropertyString(PROPID propID, UInt64 val, CPropNameValPairs &pairs)
{
  const NCOM::CPropVariant prop = val;
  AddPropertyString(propID, NULL, prop, pairs);
}

static const Byte kSpecProps[] =
{
  kpidPath,
  kpidType,
  kpidErrorType,
  kpidError,
  kpidErrorFlags,
  kpidWarning,
  kpidWarningFlags,
  kpidOffset,
  kpidPhySize,
  kpidTailSize
};

void CFolder::GetProperties(const CRecordVector<UInt32> &indices, CPropNameValPairs &pairs)
{
  std::lock_guard<std::recursive_mutex> lock(_sync->Mutex);
  if (IsBlocked())
    return;

  if (indices.Size() == 1)
  {
    const UInt32 index = indices[0];
    UInt32 numProps;
    if (Folder->GetNumberOfProperties(&numProps) == S_OK)
    {
      for (UInt32 i = 0; i < numProps; i++)
      {
        CMyComBSTR name;
        PROPID propID;
        VARTYPE varType;
        if (Folder->GetPropertyInfo(i, &name, &propID, &varType) != S_OK)
          continue;
        NCOM::CPropVariant prop;
        if (Folder->GetProperty(index, propID, &prop) != S_OK)
          continue;
        AddPropertyString(propID, name, prop, pairs);
      }
    }
    if (RawProps && RawProps->GetNumRawProps(&numProps) == S_OK)
    {
      for (UInt32 i = 0; i < numProps; i++)
      {
        CMyComBSTR name;
        PROPID propID;
        if (RawProps->GetRawPropInfo(i, &name, &propID) != S_OK)
          continue;
        const void *data;
        UInt32 dataSize;
        UInt32 propType;
        if (RawProps->GetRawProp(index, propID, &data, &dataSize, &propType) != S_OK || dataSize == 0)
          continue;
        UString s;
        if (propID == kpidNtSecure)
        {
          AString s2;
          ConvertNtSecureToString((const Byte *)data, dataSize, s2);
          s = s2.Ptr();
        }
        else if (dataSize > (1 << 8))
        {
          s = "data:";
          s.Add_UInt32(dataSize);
        }
        else
          AddHex(s, (const Byte *)data, dataSize,
              dataSize <= 8 && (propID == kpidCRC || propID == kpidChecksum));
        AddPair(pairs, GetNameOfProperty(propID, name), s);
      }
    }
    AddSeparator(pairs);
  }
  else if (indices.Size() > 1)
  {
    UInt64 packSize = 0;
    UInt64 unpackSize = 0;
    UInt64 numFiles = 0;
    UInt64 numDirs = 0;
    FOR_VECTOR (i, indices)
    {
      const UInt32 index = indices[i];
      unpackSize += GetSize_NoLock(index);
      packSize += GetNumProp_NoLock(index, kpidPackSize);
      if (GetBoolProp_NoLock(index, kpidIsDir))
      {
        numDirs++;
        numDirs += GetNumProp_NoLock(index, kpidNumSubDirs);
        numFiles += GetNumProp_NoLock(index, kpidNumSubFiles);
      }
      else
        numFiles++;
    }
    {
      UString temp;
      temp.Add_UInt32(indices.Size());
      AddPair(pairs, UString(), MyFormatNew(IDS_N_SELECTED_ITEMS, temp));
    }
    if (numDirs != 0)
      AddPropertyString(kpidNumSubDirs, numDirs, pairs);
    if (numFiles != 0)
      AddPropertyString(kpidNumSubFiles, numFiles, pairs);
    AddPropertyString(kpidSize, unpackSize, pairs);
    AddPropertyString(kpidPackSize, packSize, pairs);
    AddSeparator(pairs);
  }

  {
    NCOM::CPropVariant prop;
    if (Folder->GetFolderProperty(kpidPath, &prop) == S_OK)
      AddPropertyString(kpidName, L"Path", prop, pairs);
  }

  CMyComPtr<IFolderProperties> folderProperties;
  Folder.QueryInterface(IID_IFolderProperties, &folderProperties);
  if (folderProperties)
  {
    UInt32 numProps;
    if (folderProperties->GetNumberOfFolderProperties(&numProps) == S_OK)
    {
      for (UInt32 i = 0; i < numProps; i++)
      {
        CMyComBSTR name;
        PROPID propID;
        VARTYPE vt;
        if (folderProperties->GetFolderPropertyInfo(i, &name, &propID, &vt) != S_OK)
          continue;
        NCOM::CPropVariant prop;
        if (Folder->GetFolderProperty(propID, &prop) != S_OK)
          continue;
        AddPropertyString(propID, name, prop, pairs);
      }
    }
  }

  CMyComPtr<IGetFolderArcProps> getFolderArcProps;
  Folder.QueryInterface(IID_IGetFolderArcProps, &getFolderArcProps);
  if (!getFolderArcProps)
    return;
  CMyComPtr<IFolderArcProps> getProps;
  getFolderArcProps->GetFolderArcProps(&getProps);
  if (!getProps)
    return;

  const int kNumSpecProps = Z7_ARRAY_SIZE(kSpecProps);
  UInt32 numLevels;
  if (getProps->GetArcNumLevels(&numLevels) != S_OK)
    numLevels = 0;
  for (UInt32 level2 = 0; level2 < numLevels; level2++)
  {
    const UInt32 level = numLevels - 1 - level2;
    {
      UInt32 numProps;
      if (getProps->GetArcNumProps(level, &numProps) == S_OK)
      {
        AddSeparator(pairs);
        for (Int32 i = -(int)kNumSpecProps; i < (Int32)numProps; i++)
        {
          CMyComBSTR name;
          PROPID propID;
          VARTYPE vt;
          if (i < 0)
            propID = kSpecProps[i + kNumSpecProps];
          else if (getProps->GetArcPropInfo(level, (UInt32)i, &name, &propID, &vt) != S_OK)
            continue;
          NCOM::CPropVariant prop;
          if (getProps->GetArcProp(level, propID, &prop) != S_OK)
            continue;
          AddPropertyString(propID, name, prop, pairs);
        }
      }
    }
    if (level2 < numLevels - 1)
    {
      UInt32 numProps;
      if (getProps->GetArcNumProps2(level, &numProps) == S_OK)
      {
        AddPair(pairs, UString(kSeparatorSmall), UString());
        for (UInt32 i = 0; i < numProps; i++)
        {
          CMyComBSTR name;
          PROPID propID;
          VARTYPE vt;
          if (getProps->GetArcPropInfo2(level, i, &name, &propID, &vt) != S_OK)
            continue;
          NCOM::CPropVariant prop;
          if (getProps->GetArcProp2(level, propID, &prop) != S_OK)
            continue;
          AddPropertyString(propID, name, prop, pairs);
        }
      }
    }
  }

  // we ERROR message for NonOpen level
  CPropNameValPairs pairs2;
  for (int i = 0; i < kNumSpecProps; i++)
  {
    const PROPID propID = kSpecProps[i];
    NCOM::CPropVariant prop;
    if (getProps->GetArcProp(numLevels, propID, &prop) != S_OK)
      continue;
    AddPropertyString(propID, NULL, prop, pairs2);
  }
  if (!pairs2.IsEmpty())
  {
    AddSeparator(pairs);
    AddSeparator(pairs);
    pairs += pairs2;
  }
}


// ---------- Open ----------

HRESULT Folder_OpenFs(const FString &path, CFolder **res)
{
  *res = NULL;
  CMyComPtr<IFolderFolder> folder;
  RINOK(CreateFsFolder(path, folder))
  *res = new CFolder(folder, nullptr);
  return S_OK;
}


// FileFolderPluginOpen.cpp

static UString GetBracedType(const wchar_t *type)
{
  UString s ('[');
  s += type;
  s.Add_Char(']');
  return s;
}

static void Add_LF_ifNotEmpty(UString &s)
{
  if (!s.IsEmpty())
    s.Add_LF();
}

static UString GetArcPropString(IFolderArcProps *arcProps, UInt32 level, PROPID propID)
{
  NCOM::CPropVariant prop;
  if (arcProps->GetArcProp(level, propID, &prop) != S_OK || prop.vt == VT_EMPTY)
    return UString();
  return UString((prop.vt == VT_BSTR) ? prop.bstrVal : L"?");
}

// it returns the error message for non-open level

static UString GetNonOpenError(IFolderFolder *folder)
{
  UString m;
  CMyComPtr<IGetFolderArcProps> getFolderArcProps;
  folder->QueryInterface(IID_IGetFolderArcProps, (void **)&getFolderArcProps);
  if (!getFolderArcProps)
    return m;
  CMyComPtr<IFolderArcProps> arcProps;
  getFolderArcProps->GetFolderArcProps(&arcProps);
  if (!arcProps)
    return m;
  UInt32 level;
  if (arcProps->GetArcNumLevels(&level) != S_OK)
    level = 0;

  const UString errorType = GetArcPropString(arcProps, level, kpidErrorType);
  const UString type = GetArcPropString(arcProps, level, kpidType);
  const UString error = GetArcPropString(arcProps, level, kpidError);

  if (!errorType.IsEmpty())
    m = MyFormatNew(IDS_CANT_OPEN_AS_TYPE, GetBracedType(errorType));
  if (!error.IsEmpty())
  {
    Add_LF_ifNotEmpty(m);
    m += GetBracedType(type);
    m += " : ";
    m += GetNameOfProperty(kpidError, L"Error");
    m += " : ";
    m += error;
  }
  {
    NCOM::CPropVariant prop;
    if (arcProps->GetArcProp(level, kpidErrorFlags, &prop) == S_OK)
    {
      const UInt32 flags = GetOpenArcErrorFlags(prop);
      if (flags != 0)
      {
        Add_LF_ifNotEmpty(m);
        m += GetNameOfProperty(kpidErrorFlags, L"Errors");
        m += ": ";
        m += GetOpenArcErrorMessage(flags);
      }
    }
  }
  if (m.IsEmpty())
    return m;
  UString s = GetArcPropString(arcProps, level, kpidPath);
  s.Add_LF();
  s += m;
  return s;
}


class COpenUi Z7_final: public IOpenCallbackUI
{
public:
  bool PasswordIsDefined;
  UString Password;
  CProgressDialog *Dialog;

  Z7_IFACE_IMP(IOpenCallbackUI)
};

HRESULT COpenUi::Open_CheckBreak() { return Dialog->Sync.CheckStop(); }
HRESULT COpenUi::Open_Finished() { return Dialog->Sync.CheckStop(); }

HRESULT COpenUi::Open_SetTotal(const UInt64 *numFiles, const UInt64 *numBytes)
{
  RINOK(Dialog->Sync.CheckStop())
  Dialog->Sync.Set_NumFilesTotal(numFiles ? *numFiles : (UInt64)(Int64)-1);
  Dialog->Sync.Set_FilesProgressMode(numFiles != NULL);
  if (numBytes)
    Dialog->Sync.Set_NumBytesTotal(*numBytes);
  return S_OK;
}

HRESULT COpenUi::Open_SetCompleted(const UInt64 *numFiles, const UInt64 *numBytes)
{
  if (numFiles)
    Dialog->Sync.Set_NumFilesCur(*numFiles);
  if (numBytes)
    Dialog->Sync.Set_NumBytesCur(*numBytes);
  return Dialog->Sync.CheckStop();
}

HRESULT COpenUi::Open_CryptoGetTextPassword(BSTR *password)
{
  if (!PasswordIsDefined)
  {
    CPasswordDialog dialog;
    if (dialog.Create(*Dialog) != IDOK)
      return E_ABORT;
    Password = dialog.Password;
    PasswordIsDefined = true;
  }
  return StringToBstr(Password, password);
}


class CThreadOpen Z7_final: public CProgressThreadVirt
{
  HRESULT ProcessVirt() Z7_override;
  HRESULT Open();
public:
  IInStream *InStream;
  UString Type;
  CArcLink *Link;
  COpenUi Callback;
  CMyComPtr<IFolderFolder> Folder;
  HRESULT OpenResult;
};

HRESULT CThreadOpen::ProcessVirt()
{
  try { OpenResult = Open(); }
  catch(...) { OpenResult = E_FAIL; }
  // the caller shows the error message
  return OpenResult == E_ABORT ? E_ABORT : S_OK;
}

HRESULT CThreadOpen::Open()
{
  const FString path = Link->FilePath.IsEmpty() ? us2fs(Link->VirtualPath) : Link->FilePath;
  const int slashPos = path.ReverseFind_PathSepar();
  FString dirPrefix;
  FString fileName = path;
  if (slashPos >= 0)
  {
    dirPrefix.SetFrom(path, (unsigned)(slashPos + 1));
    fileName = path.Ptr((unsigned)(slashPos + 1));
  }

  // COpenCallbackImp object will exist after Open stage for multivolume archives
  COpenCallbackImp *openCallbackSpec = new COpenCallbackImp;
  CMyComPtr<IArchiveOpenCallback> openCallback = openCallbackSpec;
  openCallbackSpec->Callback = &Callback;
  if (InStream)
    openCallbackSpec->SetSubArchiveName(fs2us(fileName));
  else
  {
    RINOK(openCallbackSpec->Init2(dirPrefix, fileName))
  }

  CAgent *agent = new CAgent;
  CMyComPtr<IInFolderArchive> archive = agent;
  const HRESULT res = archive->Open(InStream, fs2us(path), Type, NULL, openCallback);
  if (res != S_OK)
  {
    if (res != S_FALSE)
      return res;
    if (!agent->_archiveLink.NonOpen_ErrorInfo.IsThereErrorOrWarning())
      return res;
  }
  agent->_progress_for_Open = openCallbackSpec;
  agent->_progress_ArchiveOpenCallback_for_Open = openCallback;
  HRESULT res2 = E_OUTOFMEMORY;
  try { res2 = archive->BindToRootFolder(&Folder); }
  catch(...) {}
  agent->_progress_for_Open = NULL;
  agent->_progress_ArchiveOpenCallback_for_Open = NULL;
  // Callback object will be deleted, but openCallbackSpec object can be used by volume streams
  openCallbackSpec->Callback = NULL;
  RINOK(res2)
  return res;
}

HRESULT Folder_OpenArc(CUiCallback *ui, IInStream *inStream, const UString &type,
    const std::shared_ptr<CArcLink> &link, CFolder **res, bool &encrypted, UString &errorMessage)
{
  *res = NULL;
  encrypted = false;
  errorMessage.Empty();
  if (!inStream)
  {
    if (!link->FileInfo.Find(link->FilePath))
      return GetLastError_noZero_HRESULT();
    if (link->FileInfo.IsDir())
      return S_FALSE;
  }
  link->IsVirtual = (inStream != NULL);

  CThreadOpen t;
  t.InStream = inStream;
  t.Type = type;
  t.Link = link.get();
  t.Callback.Dialog = &t;
  t.Callback.PasswordIsDefined = link->UsePassword;
  t.Callback.Password = link->Password;
  t.OpenResult = E_FAIL;
  t.WaitMode = true;
  RINOK(t.Create(LangString(IDS_OPENNING), ui))
  encrypted = t.Callback.PasswordIsDefined;
  if (t.OpenResult != S_OK && t.OpenResult != S_FALSE)
    return t.OpenResult;
  if (t.Folder)
    errorMessage = GetNonOpenError(t.Folder);
  if (t.OpenResult == S_OK)
  {
    link->UsePassword = t.Callback.PasswordIsDefined;
    link->Password = t.Callback.Password;
    *res = new CFolder(t.Folder, link);
  }
  return t.OpenResult;
}
