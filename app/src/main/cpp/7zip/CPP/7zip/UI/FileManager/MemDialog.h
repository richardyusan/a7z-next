// MemDialog.h
// Android version: CUiCallback shows the dialog

#ifndef ZIP7_INC_MEM_DIALOG_H
#define ZIP7_INC_MEM_DIALOG_H

#include "../../../Common/MyString.h"
#include "../../../Common/MyWindows.h"

#include "MemDialogRes.h"

struct CMemDialog
{
  bool NeedSave;
  bool Remember;
  bool SkipArc;
  bool TestMode;
  bool ShowRemember;
  UInt32 Required_GB;
  UInt32 Limit_GB;
  UString ArcPath;
  UString FilePath;

  void AddInfoMessage_To_String(UString &s, const UInt32 *ramSize_GB = NULL);

  CMemDialog():
    NeedSave(false),
    Remember(false),
    SkipArc(false),
    TestMode(false),
    ShowRemember(true),
    Required_GB(4),
    Limit_GB(4)
    {}
  INT_PTR Create(HWND parentWindow = NULL);
};

#endif
