// HashGUI.h

#ifndef ZIP7_INC_HASH_GUI_H
#define ZIP7_INC_HASH_GUI_H

#include "../Common/HashCalc.h"
#include "../Common/Property.h"

typedef CObjectVector<CProperty> CPropNameValPairs;

HRESULT HashCalcGUI(
    DECL_EXTERNAL_CODECS_LOC_VARS
    const NWildcard::CCensor &censor,
    const CHashOptions &options,
    CPropNameValPairs &pairs,
    HWND hwndParent);

void AddValuePair(CPropNameValPairs &pairs, UINT resourceID, UInt64 value);
void AddSizeValue(UString &s, UInt64 value);
void AddSizeValuePair(CPropNameValPairs &pairs, UINT resourceID, UInt64 value);

void AddHashBundleRes(CPropNameValPairs &s, const CHashBundle &hb);
void AddHashBundleRes(UString &s, const CHashBundle &hb);

#endif
