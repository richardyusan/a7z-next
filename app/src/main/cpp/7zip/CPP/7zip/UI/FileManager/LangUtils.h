// LangUtils.h
// Android version: Kotlin code reads the language file and calls SetLangStrings()

#ifndef ZIP7_INC_LANG_UTILS_H
#define ZIP7_INC_LANG_UTILS_H

#include "../../../Common/MyString.h"
#include "../../../Common/MyWindows.h"

void SetLangString(UInt32 langID, const UString &s, bool isTranslated);
void ClearLangStrings();

UString LangString(UInt32 langID);
void AddLangString(UString &s, UInt32 langID);
void LangString(UInt32 langID, UString &dest);
void LangString_OnlyFromLangFile(UInt32 langID, UString &dest);

#endif
