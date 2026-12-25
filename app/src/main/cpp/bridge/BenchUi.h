// BenchUi.h : benchmark. The code is based on BenchmarkDialog.cpp

#ifndef A7Z_BENCH_UI_H
#define A7Z_BENCH_UI_H

#include <mutex>

#include "../7zip/CPP/Common/MyString.h"
#include "../7zip/CPP/7zip/UI/Common/Bench.h"

struct CBenchPass
{
  CTotalBenchRes Enc;
  CTotalBenchRes Dec;
};

struct CBenchSum: public CTotalBenchRes
{
  UInt64 UnpackSize;

  CBenchSum() { Init(); }
  void Init()
  {
    CTotalBenchRes::Init();
    UnpackSize = 0;
  }
  void SetFrom_BenchInfo(const CBenchInfo &info)
  {
    NumIterations2 = 1;
    Generate_From_BenchInfo(info);
    UnpackSize = info.Get_UnpackSize_Full();
  }
  void Update(const CBenchSum &r)
  {
    Update_With_Res(r);
    UnpackSize += r.UnpackSize;
  }
};

class CBenchmark Z7_final:
  public IBenchCallback,
  public IBenchPrintCallback,
  public IBenchFreqCallback
{
  std::mutex _mutex;
  bool _exit;
  bool _finished;
  UInt32 _numPasses;
  UInt32 _numFreqThreadsPrev;
  int _deletedIndex;
  AString _text;
  UString _freqString;
  bool _freqFinished;
  CRecordVector<CBenchPass> _passes;
  CBenchSum _enc1, _enc, _dec1, _dec;

  HRESULT SetEncodeResult(const CBenchInfo &info, bool final) Z7_override;
  HRESULT SetDecodeResult(const CBenchInfo &info, bool final) Z7_override;
  void Print(const char *s) Z7_override;
  void NewLine() Z7_override;
  HRESULT CheckBreak() Z7_override;
  HRESULT AddCpuFreq(unsigned numThreads, UInt64 freq, UInt64 usage) Z7_override;
  HRESULT FreqsFinished(unsigned numThreads) Z7_override;
public:
  UInt64 DictSize;
  UInt32 NumThreads;
  UInt32 NumPassesLimit;
  bool TotalMode;

  CBenchmark();
  HRESULT Run();
  void Stop();

  // number of passes, 4 lines of 5 values, total 3 values, log
  void Poll(UStringVector &strings);
};

void Bench_GetSystemInfo(UStringVector &strings);
void Bench_GetNumThreads(UInt32 &numThreads, UInt32 &numSysThreads);

#endif
