// Settings.cpp

#include "Settings.h"

#include "../7zip/CPP/7zip/UI/Common/ZipRegistry.h"

UInt32 g_LimitGB = 0;
int g_WorkDirMode = 0;
FString g_WorkDirPath;

namespace NExtract
{
  void Save_ShowPassword(bool) {}
  bool Read_ShowPassword() { return false; }
  void Save_LimitGB(UInt32 limit_GB) { g_LimitGB = limit_GB; }
  UInt32 Read_LimitGB() { return g_LimitGB; }
}

namespace NWorkDir
{
  void CInfo::Load()
  {
    SetDefault();
    Mode = (NMode::EEnum)g_WorkDirMode;
    Path = g_WorkDirPath;
    if (Mode == NMode::kSpecified && Path.IsEmpty())
      Mode = NMode::kSystem;
    ForRemovableOnly = false;
  }
}
