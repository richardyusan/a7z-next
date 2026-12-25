// Ops.cpp

#include "Ops.h"
#include "Settings.h"

#include "../7zip/CPP/Common/StringToInt.h"
#include "../7zip/CPP/Common/Wildcard.h"

#include "../7zip/CPP/Windows/FileDir.h"
#include "../7zip/CPP/Windows/FileName.h"
#include "../7zip/CPP/Windows/PropVariant.h"
#include "../7zip/CPP/Windows/PropVariantConv.h"
#include "../7zip/CPP/Windows/System.h"

#include "../7zip/CPP/7zip/Common/StreamObjects.h"

#include "../7zip/CPP/7zip/UI/Common/Extract.h"
#include "../7zip/CPP/7zip/UI/Common/ExtractingFilePath.h"
#include "../7zip/CPP/7zip/UI/Common/HashCalc.h"
#include "../7zip/CPP/7zip/UI/Common/LoadCodecs.h"
#include "../7zip/CPP/7zip/UI/Common/Update.h"
#include "../7zip/CPP/7zip/UI/Common/WorkDir.h"
#include "../7zip/CPP/7zip/UI/Common/ZipRegistry.h"

#include "../7zip/CPP/7zip/UI/FileManager/ExtractCallback.h"
#include "../7zip/CPP/7zip/UI/FileManager/FSFolder.h"
#include "../7zip/CPP/7zip/UI/FileManager/FormatUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/LangUtils.h"
#include "../7zip/CPP/7zip/UI/FileManager/PropertyNameRes.h"
#include "../7zip/CPP/7zip/UI/FileManager/UpdateCallback100.h"
#include "../7zip/CPP/7zip/UI/FileManager/resource.h"
#include "../7zip/CPP/7zip/UI/FileManager/resourceGui.h"

#include "../7zip/CPP/7zip/UI/GUI/ExtractRes.h"
#include "../7zip/CPP/7zip/UI/GUI/HashGUI.h"
#include "../7zip/CPP/7zip/UI/GUI/UpdateCallbackGUI.h"
#include "../7zip/CPP/7zip/UI/GUI/resource2.h"

using namespace NWindows;
using namespace NFile;
using namespace NDir;

extern CCodecs *g_CodecsObj;
HRESULT LoadGlobalCodecs();

HRESULT Ops_Init()
{
  return LoadGlobalCodecs();
}

CCodecs *Get_Codecs()
{
  LoadGlobalCodecs();
  return g_CodecsObj;
}


// ---------- copy from folder : PanelCopy.cpp ----------

class CThreadCopyTo Z7_final: public CProgressThreadVirt
{
  HRESULT ProcessVirt() Z7_override;
public:
  const CCopyOptions *Options;
  const UStringVector *FsPaths;
  CMyComPtr<IFolderOperations> Operations;
  const CRecordVector<UInt32> *Indices;
  CExtractCallbackImp *CallbackSpec;
  CMyComPtr<IFolderOperationsExtractCallback> Callback;
  CHashBundle Hash;
  bool NeedShowHash;

  CThreadCopyTo(): FsPaths(NULL), NeedShowHash(false) {}
};

HRESULT CThreadCopyTo::ProcessVirt()
{
  HRESULT res;
  if (FsPaths)
    res = NFsFolder::CopyFileSystemItems(*FsPaths, us2fs(Options->Path), Options->MoveMode, Callback);
  else if (Options->TestMode)
  {
    CMyComPtr<IArchiveFolder> archiveFolder;
    Operations.QueryInterface(IID_IArchiveFolder, &archiveFolder);
    if (!archiveFolder)
      return E_NOTIMPL;
    CMyComPtr<IFolderArchiveExtractCallback> callback2;
    RINOK(Callback.QueryInterface(IID_IFolderArchiveExtractCallback, &callback2))
    res = archiveFolder->Extract(Indices->ConstData(), Indices->Size(),
        BoolToInt(Options->IncludeAltStreams),
        BoolToInt(Options->ReplaceAltStreamChars),
        NExtract::NPathMode::kCurPaths,
        NExtract::NOverwriteMode::kAsk,
        Options->Path, BoolToInt(true), callback2);
  }
  else
    res = Operations->CopyTo(
        BoolToInt(Options->MoveMode),
        Indices->ConstData(), Indices->Size(),
        BoolToInt(Options->IncludeAltStreams),
        BoolToInt(Options->ReplaceAltStreamChars),
        Options->Path, Callback);

  if (res == S_OK && !CallbackSpec->ThereAreMessageErrors)
  {
    if (!Options->HashMethods.IsEmpty())
      NeedShowHash = true;
    else if (Options->TestMode)
    {
      CProgressMessageBoxPair &pair = GetMessagePair(false);
      AddHashBundleRes(pair.Message, Hash);
    }
  }
  return res;
}

static HRESULT CopyTo2(CUiCallback *ui, CFolder *folder,
    const CRecordVector<UInt32> *indices, const UStringVector *fsPaths,
    const CCopyOptions &options)
{
  CThreadCopyTo t;
  t.CallbackSpec = new CExtractCallbackImp;
  t.Callback = t.CallbackSpec;
  t.CallbackSpec->Src_Is_IO_FS_Folder = (!folder || !folder->IsArc());
  t.CallbackSpec->ProgressDialog = &t;
  t.CallbackSpec->StreamMode = options.StreamMode;
  t.CompressingMode = false;
  t.Options = &options;
  if (indices && indices->Size() == 1)
  {
    t.Hash.FirstFileName = folder->GetPrefix_NoLock((*indices)[0]);
    t.Hash.FirstFileName += folder->GetName_NoLock((*indices)[0]);
    t.Hash.MainName = t.Hash.FirstFileName;
  }
  if (options.VirtFileSystemSpec)
  {
    t.CallbackSpec->VirtFileSystem = options.VirtFileSystemSpec;
    t.CallbackSpec->VirtFileSystemSpec = options.VirtFileSystemSpec;
  }
  t.CallbackSpec->ProcessAltStreams = options.IncludeAltStreams;
  if (!options.HashMethods.IsEmpty())
  {
    t.Hash.SetMethods(options.HashMethods);
    t.CallbackSpec->SetHashMethods(&t.Hash);
  }
  else if (options.TestMode)
    t.CallbackSpec->SetHashCalc(&t.Hash);

  t.CallbackSpec->OverwriteMode = NExtract::NOverwriteMode::kAsk;
  t.CallbackSpec->Init();
  t.FsPaths = fsPaths;
  t.Indices = indices;
  if (folder)
    t.Operations = folder->Operations;
  if (folder && folder->Arc)
  {
    t.CallbackSpec->PasswordIsDefined = folder->Arc->UsePassword;
    t.CallbackSpec->Password = folder->Arc->Password;
  }

  RINOK(t.Create(UString(), ui))

  if (t.Result == S_OK && t.CallbackSpec->IsOK() && folder && folder->Arc)
  {
    folder->Arc->UsePassword = t.CallbackSpec->PasswordIsDefined;
    folder->Arc->Password = t.CallbackSpec->Password;
  }
  if (t.NeedShowHash)
    AddHashBundleRes(ui->Pairs, t.Hash);
  return t.Result;
}

HRESULT Op_CopyTo(CUiCallback *ui, CFolder *folder, const CRecordVector<UInt32> &indices, const CCopyOptions &options)
{
  if (!folder->Operations)
    return E_NOINTERFACE;
  if (options.MoveMode)
  {
    CFolder::CLock lock(*folder);
    RINOK(lock.Lock())
    return CopyTo2(ui, folder, &indices, NULL, options);
  }
  CFolder::CReadLock lock(*folder);
  RINOK(lock.Lock())
  return CopyTo2(ui, folder, &indices, NULL, options);
}

HRESULT Op_CopyFs(CUiCallback *ui, const UStringVector &paths, const UString &destDir, bool moveMode)
{
  CCopyOptions options;
  options.MoveMode = moveMode;
  options.Path = destDir;
  return CopyTo2(ui, NULL, NULL, &paths, options);
}


// ---------- operations that change the folder : PanelCopy.cpp, PanelOperations.cpp ----------

class CThreadFolder Z7_final: public CProgressThreadVirt
{
  HRESULT ProcessVirt() Z7_override;
public:
  bool CopyFromMode;
  bool MoveMode;
  EFolderOp Type;
  UString Name;
  const CRecordVector<UInt32> *Indices;
  const UStringVector *Paths;

  CMyComPtr<IFolderFolder> Folder;
  CMyComPtr<IFolderOperations> Operations;
  CMyComPtr<IFolderArchiveUpdateCallback> Callback;
  CUpdateCallback100Imp *CallbackSpec;

  HRESULT Do(CUiCallback *ui, CFolder *folder);
};

HRESULT CThreadFolder::ProcessVirt()
{
  if (CopyFromMode)
  {
    CRecordVector<const wchar_t *> pointers;
    FOR_VECTOR (i, *Paths)
      pointers.Add((*Paths)[i]);
    return Operations->CopyFrom(BoolToInt(MoveMode), Name,
        pointers.ConstData(), pointers.Size(), Callback);
  }
  const UInt32 index = Indices->IsEmpty() ? 0 : (*Indices)[0];
  switch (Type)
  {
    case k_FolderOp_CreateFolder: return Operations->CreateFolder(Name, Callback);
    case k_FolderOp_CreateFile:   return Operations->CreateFile(Name, Callback);
    case k_FolderOp_Delete:       return Operations->Delete(Indices->ConstData(), Indices->Size(), Callback);
    case k_FolderOp_Rename:       return Operations->Rename(index, Name, Callback);
    case k_FolderOp_UpdateFile:   return Operations->CopyFromFile(index, Name, Callback);
    case k_FolderOp_Comment:
    {
      NCOM::CPropVariant prop = Name.Ptr();
      return Operations->SetProperty(index, kpidComment, &prop, Callback);
    }
    case k_FolderOp_CalcSize:
    {
      CMyComPtr<IFolderCalcItemFullSize> calc;
      Folder.QueryInterface(IID_IFolderCalcItemFullSize, &calc);
      if (!calc)
        return S_OK;
      FOR_VECTOR (i, *Indices)
      {
        RINOK(Sync.CheckStop())
        // 7-Zip ignores errors here
        if (calc->CalcItemFullSize((*Indices)[i], Callback) == E_ABORT)
          return E_ABORT;
      }
      return S_OK;
    }
  }
  return E_FAIL;
}

HRESULT CThreadFolder::Do(CUiCallback *ui, CFolder *folder)
{
  if (!folder->Operations)
    return E_NOINTERFACE;
  CFolder::CLock lock(*folder);
  RINOK(lock.Lock())
  Folder = folder->Folder;
  Operations = folder->Operations;
  CallbackSpec = new CUpdateCallback100Imp;
  Callback = CallbackSpec;
  CallbackSpec->ProgressDialog = this;
  CallbackSpec->Init();
  if (folder->Arc)
  {
    CallbackSpec->PasswordIsDefined = folder->Arc->UsePassword;
    CallbackSpec->Password = folder->Arc->Password;
  }
  RINOK(Create(UString(), ui))
  return Result;
}

HRESULT Op_CopyFrom(CUiCallback *ui, CFolder *folder, bool moveMode, const UString &prefix, const UStringVector &paths)
{
  CThreadFolder t;
  t.CopyFromMode = true;
  t.MoveMode = moveMode;
  t.Type = k_FolderOp_CreateFolder;
  t.Name = prefix;
  t.Paths = &paths;
  t.Indices = NULL;
  return t.Do(ui, folder);
}

HRESULT Op_Folder(CUiCallback *ui, CFolder *folder, EFolderOp type, const CRecordVector<UInt32> &indices, const UString &name)
{
  CThreadFolder t;
  t.CopyFromMode = false;
  t.MoveMode = false;
  t.Type = type;
  t.Name = name;
  t.Paths = NULL;
  t.Indices = &indices;
  t.WaitMode = true;
  return t.Do(ui, folder);
}


// ---------- open : PanelItemOpen.cpp ----------

static HRESULT OpenVirtFile(CUiCallback *ui, CVirtFileSystem *vfs, ISequentialOutStream *vfsRef,
    const UString &type, const std::shared_ptr<CArcLink> &link, CFolder **res, COpenRes &openRes)
{
  int index = vfs->Index_of_MainExtractedFile_in_Files;
  if (index < 0)
  {
    if (vfs->Files.Size() != 1)
      return E_FAIL;
    index = 0;
  }
  const CVirtFile &file = vfs->Files[(unsigned)index];
  CMyComPtr2_Create<IInStream, CBufInStream> bufInStream;
  bufInStream->Init(file.Data, file.WrittenSize, vfsRef);
  return Folder_OpenArc(ui, bufInStream, type, link, res, openRes.Encrypted, openRes.ErrorMessage);
}

HRESULT Op_Open(CUiCallback *ui, CFolder *parent, UInt32 index, const UString &path,
    const UString &type, const FString &tempDir, CFolder **res, COpenRes &openRes)
{
  *res = NULL;
  std::shared_ptr<CArcLink> link(new CArcLink);

  if (!parent || !parent->IsArc())
  {
    link->FilePath = us2fs(path);
    link->VirtualPath = path;
    return Folder_OpenArc(ui, NULL, type, link, res, openRes.Encrypted, openRes.ErrorMessage);
  }

  if (index >= parent->NumItems || !parent->Operations)
    return E_INVALIDARG;
  CFolder::CReadLock lock(*parent);
  RINOK(lock.Lock())
  const UString name = parent->GetName_NoLock(index);
  link->VirtualPath = path;
  link->FilePath = tempDir + us2fs(Get_Correct_FsFile_Name(name));

  {
    CMyComPtr<IInArchiveGetStream> getStream;
    parent->Folder.QueryInterface(IID_IInArchiveGetStream, &getStream);
    if (getStream)
    {
      CMyComPtr<ISequentialInStream> subSeqStream;
      getStream->GetStream(index, &subSeqStream);
      if (subSeqStream)
      {
        CMyComPtr<IInStream> subStream;
        subSeqStream.QueryInterface(IID_IInStream, &subStream);
        if (subStream)
          return Folder_OpenArc(ui, subStream, type, link, res, openRes.Encrypted, openRes.ErrorMessage);
      }
    }
  }

  CVirtFileSystem *vfs = NULL;
  CMyComPtr<ISequentialOutStream> vfsRef;
  CCopyOptions options;
  options.ReplaceAltStreamChars = parent->GetBoolProp_NoLock(index, kpidIsAltStream);
  options.Path = fs2us(tempDir);
  {
    size_t ramSize = (size_t)1 << 30;
    const bool ramSize_Defined = NSystem::GetRamSize(ramSize);
    const size_t fileLimit = ramSize_Defined ? ramSize >> 5 : (size_t)1 << 22;
    NCOM::CPropVariant prop;
    parent->Folder->GetProperty(index, kpidSize, &prop);
    UInt64 fileSize = 0;
    if (!ConvertPropVariantToUInt64(prop, fileSize))
      fileSize = fileLimit;
    if (fileSize <= fileLimit)
    {
      options.StreamMode = true;
      vfs = new CVirtFileSystem;
      vfsRef = vfs;
      vfs->FileName = name;
      vfs->IsAltStreamFile = options.ReplaceAltStreamChars;
      vfs->MaxTotalAllocSize = (size_t)fileSize + (1 << 16);
      vfs->DirPrefix = tempDir;
      options.VirtFileSystemSpec = vfs;
    }
  }

  CRecordVector<UInt32> indices;
  indices.Add(index);
  RINOK(Op_CopyTo(ui, parent, indices, options))
  if (!ui->Messages.IsEmpty())
    return E_ABORT; // the messages will be shown

  if (vfs && !vfs->WasStreamFlushedToFS())
    return OpenVirtFile(ui, vfs, vfsRef, type, link, res, openRes);
  return Folder_OpenArc(ui, NULL, type, link, res, openRes.Encrypted, openRes.ErrorMessage);
}


// ---------- extract : ExtractGUI.cpp ----------

static void AddValuePair2(UString &s, UINT resourceID, UInt64 value, bool addColon = true)
{
  AddLangString(s, resourceID);
  if (addColon)
    s.Add_Colon();
  s.Add_Space();
  s.Add_UInt64(value);
  s.Add_LF();
}

static void AddSizePair(UString &s, UINT resourceID, UInt64 value)
{
  AddLangString(s, resourceID);
  s += ": ";
  AddSizeValue(s, value);
  s.Add_LF();
}

class CThreadExtracting Z7_final: public CProgressThreadVirt
{
  HRESULT ProcessVirt() Z7_override;
public:
  CCodecs *codecs;
  CExtractCallbackImp *CallbackSpec;
  CMyComPtr<IFolderArchiveExtractCallback> Callback;
  CObjectVector<COpenType> Types;
  CIntVector ExcludedFormats;
  UStringVector ArchivePaths;
  UStringVector ArchivePathsFull;
  NWildcard::CCensorNode Censor;
  CExtractOptions Options;
  CHashBundle *HashBundle;
  CPropNameValPairs Pairs;
};

HRESULT CThreadExtracting::ProcessVirt()
{
  CDecompressStat Stat;
  Stat.Clear();
  const HRESULT res = Extract(codecs, Types, ExcludedFormats,
      ArchivePaths, ArchivePathsFull, Censor, Options,
      CallbackSpec, CallbackSpec, Callback, HashBundle,
      FinalMessage.ErrorMessage.Message, Stat);
  if (res == S_OK && CallbackSpec->IsOK())
  {
    if (HashBundle)
    {
      AddValuePair(Pairs, IDS_ARCHIVES_COLON, Stat.NumArchives);
      AddSizeValuePair(Pairs, IDS_PROP_PACKED_SIZE, Stat.PackSize);
      AddHashBundleRes(Pairs, *HashBundle);
    }
    else if (Options.TestMode)
    {
      UString s;
      AddValuePair2(s, IDS_ARCHIVES_COLON, Stat.NumArchives, false);
      AddSizePair(s, IDS_PROP_PACKED_SIZE, Stat.PackSize);
      if (Stat.NumFolders != 0)
        AddValuePair2(s, IDS_PROP_FOLDERS, Stat.NumFolders);
      AddValuePair2(s, IDS_PROP_FILES, Stat.NumFiles);
      AddSizePair(s, IDS_PROP_SIZE, Stat.UnpackSize);
      if (Stat.NumAltStreams != 0)
      {
        s.Add_LF();
        AddValuePair2(s, IDS_PROP_NUM_ALT_STREAMS, Stat.NumAltStreams);
        AddSizePair(s, IDS_PROP_ALT_STREAMS_SIZE, Stat.AltStreams_UnpackSize);
      }
      s.Add_LF();
      AddLangString(s, IDS_MESSAGE_NO_ERRORS);
      FinalMessage.OkMessage.Title = Title;
      FinalMessage.OkMessage.Message = s;
    }
  }
  return res;
}

HRESULT Op_Extract(CUiCallback *ui, const CExtractParams &p)
{
  CThreadExtracting t;
  t.codecs = Get_Codecs();
  if (!t.codecs)
    return E_OUTOFMEMORY;

  CExtractOptions &eo = t.Options;
  if (!ParseOpenTypes(*t.codecs, p.Type, t.Types))
    return E_INVALIDARG;
  // it's the same as in GUI version : all files from archive
  t.Censor.Add_Wildcard();

  eo.TestMode = p.TestMode;
  eo.StdInMode = false;
  eo.StdOutMode = false;
  eo.YesToAll = false;
  eo.PathMode = (NExtract::NPathMode::EEnum)p.PathMode;
  eo.OverwriteMode = (NExtract::NOverwriteMode::EEnum)p.OverwriteMode;
  eo.PathMode_Force = true;
  eo.OverwriteMode_Force = true;
  if (p.ElimDup >= 0)
  {
    eo.ElimDup.Def = true;
    eo.ElimDup.Val = (p.ElimDup != 0);
  }
  if (!p.TestMode)
  {
    if (!MyGetFullPathName(us2fs(p.OutDir), eo.OutputDir))
      return E_INVALIDARG;
    NName::NormalizeDirPathPrefix(eo.OutputDir);
  }

  FOR_VECTOR (i, p.ArcPaths)
  {
    t.ArchivePaths.Add(p.ArcPaths[i]);
    FString full;
    if (!MyGetFullPathName(us2fs(p.ArcPaths[i]), full))
      full = us2fs(p.ArcPaths[i]);
    t.ArchivePathsFull.Add(fs2us(full));
  }

  CHashBundle hb;
  t.HashBundle = NULL;
  if (!p.HashMethods.IsEmpty())
  {
    RINOK(hb.SetMethods(p.HashMethods))
    t.HashBundle = &hb;
  }

  t.CallbackSpec = new CExtractCallbackImp;
  t.Callback = t.CallbackSpec;
  t.CallbackSpec->ProgressDialog = &t;
  t.CallbackSpec->PasswordIsDefined = p.PasswordIsDefined;
  t.CallbackSpec->Password = p.Password;
  t.CallbackSpec->MultiArcMode = (p.ArcPaths.Size() > 1);
  t.CallbackSpec->Init();
  t.CallbackSpec->TestMode = p.TestMode;
  t.CompressingMode = false;

  RINOK(t.Create(LangString(p.TestMode ? IDS_PROGRESS_TESTING : IDS_PROGRESS_EXTRACTING), ui))
  ui->Pairs = t.Pairs;
  return t.Result;
}


// ---------- compress : UpdateGUI.cpp ----------

class CThreadUpdating Z7_final: public CProgressThreadVirt
{
  HRESULT ProcessVirt() Z7_override;
public:
  CCodecs *codecs;
  CObjectVector<COpenType> Types;
  UString ArcPath;
  CUpdateCallbackGUI Callback;
  NWildcard::CCensor Censor;
  CUpdateOptions Options;
};

HRESULT CThreadUpdating::ProcessVirt()
{
  CUpdateErrorInfo ei;
  const HRESULT res = UpdateArchive(codecs, Types, ArcPath,
      Censor, Options,
      ei, &Callback, &Callback, false); // needSetPath
  FinalMessage.ErrorMessage.Message = ei.Message.Ptr();
  ErrorPaths = ei.FileNames;
  if (res != S_OK)
    return res;
  return HRESULT_FROM_WIN32(ei.SystemError);
}

static void SetPair(CBoolPair &p, int v)
{
  if (v >= 0)
  {
    p.Def = true;
    p.Val = (v != 0);
  }
}

HRESULT Op_Update(CUiCallback *ui, const CUpdateParams &p)
{
  CThreadUpdating t;
  t.codecs = Get_Codecs();
  if (!t.codecs)
    return E_OUTOFMEMORY;
  const int formatIndex = t.codecs->FindFormatForArchiveType(p.Type);
  if (formatIndex < 0)
    return E_INVALIDARG;
  const CArcInfoEx &arcInfo = t.codecs->Formats[(unsigned)formatIndex];
  if (!arcInfo.UpdateEnabled)
    return E_NOTIMPL;

  CUpdateOptions &uo = t.Options;
  uo.MethodMode.Type = COpenType();
  uo.MethodMode.Type_Defined = true;
  uo.MethodMode.Type.FormatIndex = formatIndex;
  t.Types.Add(uo.MethodMode.Type);

  FOR_VECTOR (i, p.Props)
  {
    const UString &s = p.Props[i];
    CProperty prop;
    const int pos = s.Find(L'=');
    if (pos < 0)
      prop.Name = s;
    else
    {
      prop.Name.SetFrom(s, (unsigned)pos);
      prop.Value = s.Ptr((unsigned)pos + 1);
    }
    uo.MethodMode.Properties.Add(prop);
  }

  {
    CUpdateArchiveCommand c;
    switch (p.UpdateMode)
    {
      case 1:  c.ActionSet = NUpdateArchive::k_ActionSet_Update; break;
      case 2:  c.ActionSet = NUpdateArchive::k_ActionSet_Fresh; break;
      case 3:  c.ActionSet = NUpdateArchive::k_ActionSet_Sync; break;
      default: c.ActionSet = NUpdateArchive::k_ActionSet_Add; break;
    }
    uo.Commands.Add(c);
  }
  uo.PathMode = (NWildcard::ECensorPathMode)p.PathMode;
  uo.OpenShareForWrite = p.OpenShareForWrite;
  uo.DeleteAfterCompressing = p.DeleteAfter;
  uo.SetArcMTime = p.SetArcMTime;
  uo.PreserveATime = p.PreserveATime;
  SetPair(uo.SymLinks, p.SymLinks);
  SetPair(uo.HardLinks, p.HardLinks);
  FOR_VECTOR (i, p.Volumes)
  {
    const wchar_t *end;
    const UInt64 v = ConvertStringToUInt64(p.Volumes[i], &end);
    if (v == 0)
      return E_INVALIDARG;
    uo.VolumesSizes.Add(v);
  }

  FString arcPathFull;
  if (!MyGetFullPathName(us2fs(p.ArcPath), arcPathFull))
    return E_INVALIDARG;
  t.ArcPath = fs2us(arcPathFull);

  uo.ArchivePath.VolExtension = arcInfo.GetMainExt();
  if (!p.SfxModule.IsEmpty())
  {
    uo.SfxMode = true;
    uo.SfxModule = p.SfxModule;
    uo.ArchivePath.BaseExtension = "run";
  }
  else
    uo.ArchivePath.BaseExtension = uo.ArchivePath.VolExtension;
  uo.ArchivePath.ParseFromPath(t.ArcPath, p.ExactName ? k_ArcNameMode_Exact : k_ArcNameMode_Smart);

  {
    NWorkDir::CInfo workDirInfo;
    workDirInfo.Load();
    if (workDirInfo.Mode != NWorkDir::NMode::kCurrent)
    {
      FString namePart;
      uo.WorkingDir = GetWorkDir(workDirInfo, arcPathFull, namePart);
      CreateComplexDir(uo.WorkingDir);
    }
  }

  FOR_VECTOR (i, p.Paths)
    t.Censor.AddPreItem_NoWildcard(p.Paths[i]);

  t.Callback.PasswordIsDefined = !p.Password.IsEmpty();
  t.Callback.Password = p.Password;
  t.Callback.ProgressDialog = &t;
  t.Callback.Init();

  RINOK(t.Create(LangString(arcInfo.Flags_HashHandler() ? IDS_CHECKSUM_CALCULATING : IDS_PROGRESS_COMPRESSING), ui))
  return t.Result;
}


// ---------- hash ----------

HRESULT Op_Hash(CUiCallback *ui, const UStringVector &paths, const UStringVector &methods)
{
  NWildcard::CCensor censor;
  FOR_VECTOR (i, paths)
    censor.AddPreItem_NoWildcard(paths[i]);
  censor.AddPathsToCensor(NWildcard::k_RelatPath);
  CHashOptions options;
  options.Methods = methods;
  options.PathMode = NWildcard::k_RelatPath;
  return HashCalcGUI(censor, options, ui->Pairs, ui);
}
