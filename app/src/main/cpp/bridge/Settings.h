// Settings.h : settings that 7-Zip code reads from registry in Windows. Kotlin code sets them.

#ifndef A7Z_SETTINGS_H
#define A7Z_SETTINGS_H

#include "../7zip/CPP/Common/MyTypes.h"
#include "../7zip/CPP/Common/MyString.h"

extern UInt32 g_LimitGB;   // 0 : not defined
extern int g_WorkDirMode;  // NWorkDir::NMode
extern FString g_WorkDirPath;

#endif
