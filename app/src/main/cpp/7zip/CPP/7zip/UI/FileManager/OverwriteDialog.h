// OverwriteDialog.h
// Android version: CUiCallback shows the dialog

#ifndef ZIP7_INC_OVERWRITE_DIALOG_H
#define ZIP7_INC_OVERWRITE_DIALOG_H

#include "../../../Common/MyString.h"
#include "../../../Common/MyWindows.h"

#include "OverwriteDialogRes.h"

namespace NOverwriteDialog
{
  struct CFileInfo
  {
    bool Size_IsDefined;
    bool Time_IsDefined;
    bool Is_FileSystemFile;
    UInt64 Size;
    FILETIME Time;
    UString Path;

    void SetTime(const FILETIME &t)
    {
      Time = t;
      Time_IsDefined = true;
    }
    
    void SetTime2(const FILETIME *t)
    {
      if (!t)
        Time_IsDefined = false;
      else
        SetTime(*t);
    }

    void SetSize(UInt64 size)
    {
      Size = size;
      Size_IsDefined = true;
    }

    void SetSize2(const UInt64 *size)
    {
      if (!size)
        Size_IsDefined = false;
      else
        SetSize(*size);
    }

    CFileInfo():
      Size_IsDefined(false),
      Time_IsDefined(false),
      Is_FileSystemFile(false)
      {}
  };
}

struct COverwriteDialog
{
  bool ShowExtraButtons;
  bool DefaultButton_is_NO;

  NOverwriteDialog::CFileInfo OldFileInfo;
  NOverwriteDialog::CFileInfo NewFileInfo;

  COverwriteDialog(): ShowExtraButtons(true), DefaultButton_is_NO(false) {}
  INT_PTR Create(HWND parent = NULL);
};

#endif
