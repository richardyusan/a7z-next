// LangUtils.cpp
// Android version

#include "StdAfx.h"

#include <map>
#include <mutex>

#include "LangUtils.h"

struct CLangItem
{
  UString Text;
  bool IsTranslated;
};

static std::map<UInt32, CLangItem> g_Strings;
static std::mutex g_Mutex;

void ClearLangStrings()
{
  std::lock_guard<std::mutex> lock(g_Mutex);
  g_Strings.clear();
}

void SetLangString(UInt32 langID, const UString &s, bool isTranslated)
{
  std::lock_guard<std::mutex> lock(g_Mutex);
  CLangItem &item = g_Strings[langID];
  item.Text = s;
  item.IsTranslated = isTranslated;
}

void LangString(UInt32 langID, UString &dest)
{
  std::lock_guard<std::mutex> lock(g_Mutex);
  const std::map<UInt32, CLangItem>::const_iterator it = g_Strings.find(langID);
  if (it == g_Strings.end())
    dest.Empty();
  else
    dest = it->second.Text;
}

UString LangString(UInt32 langID)
{
  UString s;
  LangString(langID, s);
  return s;
}

void AddLangString(UString &s, UInt32 langID)
{
  s += LangString(langID);
}

void LangString_OnlyFromLangFile(UInt32 langID, UString &dest)
{
  dest.Empty();
  std::lock_guard<std::mutex> lock(g_Mutex);
  const std::map<UInt32, CLangItem>::const_iterator it = g_Strings.find(langID);
  if (it != g_Strings.end() && it->second.IsTranslated)
    dest = it->second.Text;
}
