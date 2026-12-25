// Split.cpp : split file, combine files. The code is from PanelSplitFile.cpp (7-Zip File Manager)

#include "Ops.h"

#include "../7zip/C/Alloc.h"

#include "../7zip/CPP/Common/IntToString.h"
#include "../7zip/CPP/Windows/ErrorMsg.h"
#include "../7zip/CPP/Windows/FileDir.h"
#include "../7zip/CPP/Windows/FileIO.h"
#include "../7zip/CPP/Windows/FileName.h"

using namespace NWindows;
using namespace NFile;
using namespace NDir;

static const char * const g_Message_FileWriteError = "File write error";

struct CVolSeqName
{
  FString Extension;
  
  CVolSeqName(UInt64 numVolumes)
  {
    Extension = "00";
    do
    {
      Extension.Add_Char('0');
      numVolumes /= 10;
    }
    while (numVolumes > 99);
  }
  
  void PrepareNextName()
  {
    unsigned i = Extension.Len();
    do
    {
      const FChar c = Extension[--i];
      if (c != '9')
      {
        Extension.ReplaceOneCharAtPos(i, (FChar)(c + 1));
        return;
      }
      Extension.ReplaceOneCharAtPos(i, '0');
    }
    while (i);
    Extension.InsertAtFront((FChar)'1');
  }
};


class CMyBuffer
{
  void *_data;
public:
  CMyBuffer(): _data(NULL) {}
  ~CMyBuffer() { ::MidFree(_data); }
  operator void *() { return _data; }
  bool Allocate(size_t size)
  {
    if (_data)
      return false;
    _data = ::MidAlloc(size);
    return _data != NULL;
  }
};


class CThreadSplit: public CProgressThreadVirt
{
  HRESULT ProcessVirt() Z7_override;
public:
  FString FilePath;
  FString VolBasePath;
  UInt64 NumVolumes;
  CRecordVector<UInt64> VolumeSizes; // VolumeSizes.Size() > 0
};


class CPreAllocOutFile
{
  UInt64 _preAllocSize;
public:
  UInt64 Written;
  NIO::COutFile File;
  
  CPreAllocOutFile(): _preAllocSize(0), Written(0) {}
  
  ~CPreAllocOutFile()
  {
    SetCorrectFileLength();
  }

  void PreAlloc(UInt64 preAllocSize)
  {
    _preAllocSize = 0;
    if (File.SetLength(preAllocSize))
      _preAllocSize = preAllocSize;
    #ifdef _WIN32
    File.SeekToBegin();
    #else
    File.seekToBegin();
    #endif
  }

  bool Write(const void *data, UInt32 size, UInt32 &processedSize) throw()
  {
    #ifdef _WIN32
    bool res = File.Write(data, size, processedSize);
    #else
    size_t processed = 0;
    const bool res = (File.write_full(data, size, processed) != -1);
    processedSize = (UInt32)processed;
    #endif
    Written += processedSize;
    return res;
  }

  void Close()
  {
    SetCorrectFileLength();
    _preAllocSize = 0;
    Written = 0;
    File.Close();
  }

  void SetCorrectFileLength()
  {
    if (Written < _preAllocSize)
    {
      File.SetLength(Written);
      _preAllocSize = 0;
    }
  }
};


static const UInt32 kBufSize = (1 << 20);

static bool File_Read(NIO::CInFile &file, void *data, UInt32 size, UInt32 &processedSize)
{
  #ifdef _WIN32
  return file.Read(data, size, processedSize);
  #else
  size_t processed = 0;
  const bool res = file.ReadFull(data, size, processed);
  processedSize = (UInt32)processed;
  return res;
  #endif
}

HRESULT CThreadSplit::ProcessVirt()
{
  NIO::CInFile inFile;
  if (!inFile.Open(FilePath))
    return GetLastError_noZero_HRESULT();

  CPreAllocOutFile outFile;
  
  CMyBuffer buffer;
  if (!buffer.Allocate(kBufSize))
    return E_OUTOFMEMORY;
  
  CVolSeqName seq(NumVolumes);
  
  UInt64 length;
  if (!inFile.GetLength(length))
    return GetLastError_noZero_HRESULT();
  
  CProgressSync &sync = Sync;
  sync.Set_NumFilesTotal(NumVolumes);
  sync.Set_NumBytesTotal(length);
  
  UInt64 pos = 0, prev = 0, numFiles = 0;
  unsigned volIndex = 0;

  for (;;)
  {
    const UInt64 volSize = VolumeSizes[volIndex];
    UInt32 needSize = kBufSize;
    {
      const UInt64 rem = volSize - outFile.Written;
      if (needSize > rem)
        needSize = (UInt32)rem;
    }
    {
      UInt32 processedSize = 0;
      if (!File_Read(inFile, buffer, needSize, processedSize))
        return GetLastError_noZero_HRESULT();
      if (processedSize == 0)
        break;
      needSize = processedSize;
    }
  
    if (outFile.Written == 0)
    {
      FString name = VolBasePath;
      name.Add_Dot();
      seq.PrepareNextName();
      name += seq.Extension;
      sync.Set_FilePath(fs2us(name));
      if (!outFile.File.Create_NEW(name))
      {
        const HRESULT res = GetLastError_noZero_HRESULT();
        AddErrorPath(name);
        return res;
      }
      UInt64 expectSize = volSize;
      if (pos < length)
      {
        const UInt64 rem = length - pos;
        if (expectSize > rem)
          expectSize = rem;
      }
      outFile.PreAlloc(expectSize);
    }

    {
      UInt32 processedSize = 0;
      if (!outFile.Write(buffer, needSize, processedSize))
        return GetLastError_noZero_HRESULT();
      if (needSize != processedSize)
        throw g_Message_FileWriteError;
      pos += processedSize;
    }
    
    if (outFile.Written == volSize)
    {
      outFile.Close();
      sync.Set_NumFilesCur(++numFiles);
      if (volIndex + 1 < VolumeSizes.Size())
        volIndex++;
    }

    if (pos - prev >= ((UInt32)1 << 22) || outFile.Written == 0)
    {
      prev = pos;
      RINOK(sync.Set_NumBytesCur(pos))
    }
  }

  return S_OK;
}


// volSizes.Size() > 0
inline UInt64 GetNumberOfVolumes(UInt64 size, const CRecordVector<UInt64> &volSizes)
{
  const unsigned numVols = volSizes.Size();
  if (numVols == 0) // optional check
    return 1;
  const UInt64 *volSizesPtr = volSizes.ConstData();
  UInt64 volSize;
  unsigned i = 0;
  do
  {
    volSize = volSizesPtr[i++];
    if (volSize >= size)
      return i;
    size -= volSize;
  }
  while (i < numVols);
  if (volSize == 0)
    return (UInt64)(Int64)-1;
  return numVols + (size - 1) / volSize + 1;
}


class CThreadCombine: public CProgressThreadVirt
{
  HRESULT ProcessVirt() Z7_override;
public:
  FString InputDirPrefix;
  FStringVector Names;
  FString OutputPath;
  UInt64 TotalSize;
};

HRESULT CThreadCombine::ProcessVirt()
{
  NIO::COutFile outFile;
  if (!outFile.Create_NEW(OutputPath))
  {
    const HRESULT res = GetLastError_noZero_HRESULT();
    AddErrorPath(OutputPath);
    return res;
  }
  
  CProgressSync &sync = Sync;
  sync.Set_NumBytesTotal(TotalSize);
  sync.Set_NumFilesTotal(Names.Size());
  
  CMyBuffer bufferObject;
  if (!bufferObject.Allocate(kBufSize))
    return E_OUTOFMEMORY;
  Byte *buffer = (Byte *)(void *)bufferObject;
  UInt64 pos = 0;
  FOR_VECTOR (i, Names)
  {
    NIO::CInFile inFile;
    const FString nextName = InputDirPrefix + Names[i];
    sync.Set_NumFilesCur(i);
    sync.Set_FilePath(fs2us(nextName));
    if (!inFile.Open(nextName))
    {
      const HRESULT res = GetLastError_noZero_HRESULT();
      AddErrorPath(nextName);
      return res;
    }
    for (;;)
    {
      UInt32 processedSize;
      if (!File_Read(inFile, buffer, kBufSize, processedSize))
      {
        const HRESULT res = GetLastError_noZero_HRESULT();
        AddErrorPath(nextName);
        return res;
      }
      if (processedSize == 0)
        break;
      const UInt32 needSize = processedSize;
      #ifdef _WIN32
      const bool writeRes = outFile.Write(buffer, needSize, processedSize);
      #else
      const bool writeRes = outFile.WriteFull(buffer, needSize);
      #endif
      if (!writeRes)
      {
        const HRESULT res = GetLastError_noZero_HRESULT();
        AddErrorPath(OutputPath);
        return res;
      }
      if (needSize != processedSize)
        throw g_Message_FileWriteError;
      pos += processedSize;
      RINOK(sync.Set_NumBytesCur(pos))
    }
  }
  return S_OK;
}


HRESULT Op_Split(CUiCallback *ui, const UString &filePath, const UString &volBasePath,
    const CRecordVector<UInt64> &sizes, UInt64 numVolumes)
{
  if (sizes.IsEmpty())
    return E_INVALIDARG;
  CThreadSplit t;
  t.ShowCompressionInfo = false;
  t.NumVolumes = numVolumes;
  t.FilePath = us2fs(filePath);
  t.VolBasePath = us2fs(volBasePath);
  t.VolumeSizes = sizes;
  RINOK(t.Create(UString(), ui))
  return t.Result;
}

HRESULT Op_Combine(CUiCallback *ui, const UString &dirPrefix, const UStringVector &names,
    const UString &outputPath, UInt64 totalSize)
{
  CThreadCombine t;
  t.ShowCompressionInfo = false;
  t.InputDirPrefix = us2fs(dirPrefix);
  FOR_VECTOR (i, names)
    t.Names.Add(us2fs(names[i]));
  t.OutputPath = us2fs(outputPath);
  t.TotalSize = totalSize;
  RINOK(t.Create(UString(), ui))
  return t.Result;
}
