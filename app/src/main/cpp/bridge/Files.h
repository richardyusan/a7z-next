// Files.h : simple functions for files. They are used by dialogs, by notepad and by root explorer

#ifndef A7Z_FILES_H
#define A7Z_FILES_H

#include <string>
#include <vector>

#include <sys/types.h>

// functions return 0 or (errno) value

struct CFileStat
{
  unsigned Mode;
  unsigned Uid;
  unsigned Gid;
  unsigned long long NumLinks;
  unsigned long long INode;
  long long Size;
  long long MTime; // in milliseconds
};

int File_Stat(const char *path, bool followLink, CFileStat &st);
int File_ReadLink(const char *path, std::string &target);
// if (target) is empty, it deletes symbolic link (path)
int File_Link(const char *path, const char *target, bool hardLink);
/* recursive mode doesn't change symbolic links and doesn't follow them.
   if (dirsNeedX), directories get (x) bit for each (r) bit in recursive mode */
int File_Chmod(const char *path, unsigned mode, bool recursive, bool dirsNeedX);
int File_Chown(const char *path, unsigned uid, unsigned gid, bool recursive);
std::string File_OwnerName(unsigned id, bool isGroup);
std::string File_SecurityContext(const char *path);
int File_Read(const char *path, long long offset, size_t maxSize, std::vector<char> &data);
// it writes to existing file, so owner, permissions and hard links of file are not changed
int File_Write(const char *path, const void *data, size_t size);
int File_Remount(const char *path, bool writable, std::string &mountPoint);
// it returns: 0 - read-only, 1 - writable, -1 - unknown
int File_IsMountWritable(const char *path, std::string &mountPoint);
int File_Space(const char *path, long long &total, long long &available);

#endif
