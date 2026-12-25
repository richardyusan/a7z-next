// BenchUi.cpp

#include "../7zip/CPP/7zip/UI/FileManager/StdAfx.h"

#include "BenchUi.h"

#include "../7zip/C/7zVersion.h"
#include "../7zip/CPP/Common/IntToString.h"
#include "../7zip/CPP/Common/StringConvert.h"
#include "../7zip/CPP/Windows/SystemInfo.h"

using namespace NWindows;

static const unsigned kNumPassesMax = 14;

CBenchmark::CBenchmark():
    _exit(false),
    _finished(false),
    _numPasses(0),
    _numFreqThreadsPrev(0),
    _deletedIndex(-1),
    _freqFinished(false),
    DictSize((UInt64)1 << 24),
    NumThreads(1),
    NumPassesLimit(1),
    TotalMode(false)
    {}

static UInt64 GetMips(UInt64 ips) { return (ips + 500000) / 1000000; }

static void AddDot3(UString &s, UInt64 val)
{
  s.Add_UInt64(val / 1000);
  s.Add_Dot();
  const unsigned rem = (unsigned)(val % 1000);
  s.Add_Char((char)('0' + rem / 100));
  s.Add_Char((char)('0' + rem / 10 % 10));
  s.Add_Char((char)('0' + rem % 10));
}

static UInt64 GetRating(const CTotalBenchRes &info)
{
  UInt64 numIter = info.NumIterations2;
  if (numIter == 0)
    numIter = 1000000;
  return GetMips(info.Rating / numIter);
}

static void AddUsageString(UString &s, const CTotalBenchRes &info)
{
  UInt64 numIter = info.NumIterations2;
  if (numIter == 0)
    numIter = 1000000;
  UString s2;
  s2.Add_UInt64(Benchmark_GetUsage_Percents(info.Usage / numIter));
  s2.Add_Char('%');
  for (unsigned len = s2.Len(); len < 5; len++)
    s.Add_Space();
  s += s2;
}

static void AddRatingsLine(UString &s, const CTotalBenchRes &enc, const CTotalBenchRes &dec)
{
  AddDot3(s, GetRating(enc));
  s += "  ";
  AddDot3(s, GetRating(dec));
  CTotalBenchRes tot;
  tot.SetSum(enc, dec);
  s += "  ";
  AddDot3(s, GetRating(tot));
  s.Add_Space();
  AddUsageString(s, tot);
}

// usage, speed, RPU, rating, size
static void AddRes(UStringVector &strings, const CBenchSum &info)
{
  if (info.NumIterations2 == 0)
  {
    for (unsigned i = 0; i < 5; i++)
      strings.AddNew();
    return;
  }
  {
    UString &s = strings.AddNew();
    s.Add_UInt64(Benchmark_GetUsage_Percents(info.Usage / info.NumIterations2));
    s.Add_Char('%');
  }
  {
    UString &s = strings.AddNew();
    s.Add_UInt64((info.Speed >> 10) / info.NumIterations2);
    s += " KB/s";
  }
  {
    UString &s = strings.AddNew();
    AddDot3(s, GetMips(info.RPU / info.NumIterations2));
    s += " GIPS";
  }
  {
    UString &s = strings.AddNew();
    AddDot3(s, GetMips(info.Rating / info.NumIterations2));
    s += " GIPS";
  }
  {
    UString &s = strings.AddNew();
    if (info.UnpackSize >= ((UInt64)1 << 40))
    {
      s.Add_UInt64(info.UnpackSize >> 30);
      s += " GB";
    }
    else
    {
      s.Add_UInt64(info.UnpackSize >> 20);
      s += " MB";
    }
  }
}

void CBenchmark::Poll(UStringVector &strings)
{
  std::lock_guard<std::mutex> lock(_mutex);
  strings.AddNew().Add_UInt32(_numPasses);
  AddRes(strings, _enc1);
  AddRes(strings, _enc);
  AddRes(strings, _dec1);
  AddRes(strings, _dec);
  {
    CBenchSum tot;
    if (_finished)
    {
      tot = _enc;
      tot.Update(_dec);
    }
    AddRes(strings, tot);
  }
  UString s;
  if (TotalMode)
    s = _text.Ptr();
  else
  {
    if (_freqFinished)
      s = _freqString;
    if (!_passes.IsEmpty())
    {
      if (!s.IsEmpty())
        s.Add_LF();
      s += "Compr Decompr Total   CPU";
      s.Add_LF();
    }
    FOR_VECTOR (i, _passes)
    {
      if (i != 0)
        s.Add_LF();
      if ((int)i == _deletedIndex)
      {
        s += "...";
        s.Add_LF();
      }
      AddRatingsLine(s, _passes[i].Enc, _passes[i].Dec);
    }
    if (_finished)
    {
      s.Add_LF();
      s += "-------------";
      s.Add_LF();
      AddRatingsLine(s, _enc, _dec);
    }
  }
  strings.Add(s);
}

void CBenchmark::Stop()
{
  std::lock_guard<std::mutex> lock(_mutex);
  _exit = true;
}

HRESULT CBenchmark::SetEncodeResult(const CBenchInfo &info, bool final)
{
  std::lock_guard<std::mutex> lock(_mutex);
  if (_exit)
    return E_ABORT;
  {
    UInt64 dictSize = DictSize;
    if (!final && dictSize > info.UnpackSize)
      dictSize = info.UnpackSize;
    _enc1.Rating = info.GetRating_LzmaEnc(dictSize);
  }
  _enc1.SetFrom_BenchInfo(info); // it uses Rating
  if (final)
    _enc.Update(_enc1);
  return S_OK;
}

HRESULT CBenchmark::SetDecodeResult(const CBenchInfo &info, bool final)
{
  std::lock_guard<std::mutex> lock(_mutex);
  if (_exit)
    return E_ABORT;
  _dec1.Rating = info.GetRating_LzmaDec();
  _dec1.SetFrom_BenchInfo(info);
  if (final)
    _dec.Update(_dec1);
  return S_OK;
}

void CBenchmark::Print(const char *s)
{
  std::lock_guard<std::mutex> lock(_mutex);
  _text += s;
}

void CBenchmark::NewLine()
{
  Print("\n");
}

HRESULT CBenchmark::CheckBreak()
{
  std::lock_guard<std::mutex> lock(_mutex);
  return _exit ? E_ABORT : S_OK;
}

HRESULT CBenchmark::AddCpuFreq(unsigned numThreads, UInt64 freq, UInt64 usage)
{
  std::lock_guard<std::mutex> lock(_mutex);
  UString &s = _freqString;
  if (_numFreqThreadsPrev != numThreads)
  {
    _numFreqThreadsPrev = numThreads;
    if (!s.IsEmpty())
      s.Add_LF();
    s.Add_UInt32(numThreads);
    s += "T Frequency (MHz):";
    s.Add_LF();
  }
  s.Add_Space();
  if (numThreads != 1)
  {
    s.Add_UInt64(Benchmark_GetUsage_Percents(usage));
    s.Add_Char('%');
    s.Add_Space();
  }
  s.Add_UInt64(GetMips(freq));
  return _exit ? E_ABORT : S_OK;
}

HRESULT CBenchmark::FreqsFinished(unsigned /* numThreads */)
{
  std::lock_guard<std::mutex> lock(_mutex);
  _freqFinished = true;
  return _exit ? E_ABORT : S_OK;
}

HRESULT CBenchmark::Run()
{
  for (UInt32 passIndex = 0;; passIndex++)
  {
    RINOK(CheckBreak())
    CObjectVector<CProperty> props;
    if (!TotalMode)
    {
      CProperty prop;
      prop.Name = "mt";
      prop.Value.Add_UInt32(NumThreads);
      props.Add(prop);
      prop.Name = 'd';
      prop.Name.Add_UInt32((UInt32)(DictSize >> 10));
      prop.Name.Add_Char('k');
      prop.Value.Empty();
      props.Add(prop);
    }
    HRESULT res;
    try
    {
      res = Bench(
          TotalMode ? this : NULL,
          TotalMode ? NULL : this,
          props, 1, false,
          (!TotalMode && passIndex == 0) ? this : NULL);
    }
    catch(...) { res = E_FAIL; }
    RINOK(res)

    std::lock_guard<std::mutex> lock(_mutex);
    _numPasses++;
    if (TotalMode)
    {
      _finished = true;
      return S_OK;
    }
    {
      CBenchPass pair;
      pair.Enc = _enc1;
      pair.Dec = _dec1;
      _passes.Add(pair);
    }
    if (_passes.Size() > kNumPassesMax)
    {
      _deletedIndex = (int)(kNumPassesMax / 4);
      _passes.Delete((unsigned)_deletedIndex);
    }
    if (_numPasses >= NumPassesLimit)
    {
      _finished = true;
      return S_OK;
    }
  }
}

void Bench_GetNumThreads(UInt32 &numThreads, UInt32 &numSysThreads)
{
  NSystem::CProcessAffinity threadsInfo;
  threadsInfo.InitST();
  numThreads = numSysThreads = 1;
  threadsInfo.Get_and_return_NumProcessThreads_and_SysThreads(numThreads, numSysThreads);
  if (numSysThreads == 0)
    numSysThreads = 1;
  if (numThreads == 0)
    numThreads = 1;
}

// threads, system 1, system 2, CPU name, features, version
void Bench_GetSystemInfo(UStringVector &strings)
{
  NSystem::CProcessAffinity threadsInfo;
  threadsInfo.InitST();
  UInt32 numCPUs = 1, numCPUs_Sys = 1;
  threadsInfo.Get_and_return_NumProcessThreads_and_SysThreads(numCPUs, numCPUs_Sys);
  AString s ("/ ");
  s.Add_UInt32(numCPUs);
  s += GetProcessThreadsInfo(threadsInfo);
  strings.Add(UString(s.Ptr()));
  AString s2;
  s.Empty();
  GetSysInfo(s, s2);
  strings.Add(UString(s.Ptr()));
  strings.Add(s == s2 ? UString() : UString(s2.Ptr()));
  s.Empty();
  s2.Empty();
  GetCpuName_MultiLine(s, s2);
  strings.Add(UString(s.Ptr()));
  s.Empty();
  GetOsInfoText(s);
  s += " : ";
  AddCpuFeatures(s);
  strings.Add(UString(s.Ptr()));
  strings.Add(UString("A7z-next " MY_VERSION_CPU));
}
