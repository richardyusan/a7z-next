// PasswordDialog.h
// Android version: CUiCallback shows the dialog

#ifndef ZIP7_INC_PASSWORD_DIALOG_H
#define ZIP7_INC_PASSWORD_DIALOG_H

#include "../../../Common/MyString.h"
#include "../../../Common/MyWindows.h"

struct CPasswordDialog
{
  UString Password;
  bool ShowPassword;

  CPasswordDialog(): ShowPassword(false) {}
  INT_PTR Create(HWND parentWindow = NULL);
};

#endif
