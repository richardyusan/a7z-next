// Ops.h : operations with progress. The code is based on code of 7-Zip File Manager and 7-Zip GUI (7zG)

#ifndef A7Z_OPS_H
#define A7Z_OPS_H

#include "Folder.h"

#include "../7zip/CPP/7zip/UI/FileManager/ExtractCallback.h"

struct COpenRes
{
  bool Encrypted;
  UString ErrorMessage;
  COpenRes(): Encrypted(false) {}
};

/* it opens file (path) or item (index) from (parent) folder, if (parent->IsArc()).
   tempDir : it's folder for extracted file with separator at the end */
HRESULT Op_Open(CUiCallback *ui, CFolder *parent, UInt32 index, const UString &path,
    const UString &type, const FString &tempDir, CFolder **res, COpenRes &openRes);

struct CCopyOptions
{
  bool MoveMode;
  bool TestMode;
  bool StreamMode;
  bool IncludeAltStreams;
  bool ReplaceAltStreamChars;
  UString Path;
  UStringVector HashMethods;
  CVirtFileSystem *VirtFileSystemSpec;

  CCopyOptions():
      MoveMode(false),
      TestMode(false),
      StreamMode(false),
      IncludeAltStreams(true),
      ReplaceAltStreamChars(false),
      VirtFileSystemSpec(NULL)
      {}
};

HRESULT Op_CopyTo(CUiCallback *ui, CFolder *folder, const CRecordVector<UInt32> &indices, const CCopyOptions &options);
HRESULT Op_CopyFs(CUiCallback *ui, const UStringVector &paths, const UString &destDir, bool moveMode);
HRESULT Op_CopyFrom(CUiCallback *ui, CFolder *folder, bool moveMode, const UString &prefix, const UStringVector &paths);

enum EFolderOp
{
  k_FolderOp_CreateFolder = 0,
  k_FolderOp_CreateFile,
  k_FolderOp_Delete,
  k_FolderOp_Rename,
  k_FolderOp_Comment,
  k_FolderOp_UpdateFile,
  k_FolderOp_CalcSize
};

HRESULT Op_Folder(CUiCallback *ui, CFolder *folder, EFolderOp type, const CRecordVector<UInt32> &indices, const UString &name);

struct CExtractParams
{
  UStringVector ArcPaths;
  UString OutDir;
  UString Type;
  UString Password;
  bool PasswordIsDefined;
  bool TestMode;
  int ElimDup;       // -1 : not defined
  int PathMode;      // NExtract::NPathMode
  int OverwriteMode; // NExtract::NOverwriteMode
  UStringVector HashMethods;
};

HRESULT Op_Extract(CUiCallback *ui, const CExtractParams &p);

struct CUpdateParams
{
  UString ArcPath;    // path with extension
  UString Type;
  UStringVector Paths;
  UStringVector Props;    // "name=value"
  UStringVector Volumes;  // sizes of volumes
  UString Password;
  FString SfxModule;      // Sfx mode is used, if it's not empty
  int UpdateMode;         // 0:add 1:update 2:fresh 3:sync
  int PathMode;           // NWildcard::ECensorPathMode
  bool ExactName;         // don't add extension
  bool OpenShareForWrite;
  bool DeleteAfter;
  int SymLinks;           // -1 : not defined
  int HardLinks;
  bool SetArcMTime;
  bool PreserveATime;
};

HRESULT Op_Update(CUiCallback *ui, const CUpdateParams &p);

HRESULT Op_Hash(CUiCallback *ui, const UStringVector &paths, const UStringVector &methods);

// Split.cpp
HRESULT Op_Split(CUiCallback *ui, const UString &filePath, const UString &volBasePath,
    const CRecordVector<UInt64> &sizes, UInt64 numVolumes);
HRESULT Op_Combine(CUiCallback *ui, const UString &dirPrefix, const UStringVector &names,
    const UString &outputPath, UInt64 totalSize);

HRESULT Ops_Init();
CCodecs *Get_Codecs();

#endif
