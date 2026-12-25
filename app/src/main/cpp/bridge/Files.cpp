// Files.cpp

#include "Files.h"

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <limits.h>
#include <pwd.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include <sys/ioctl.h>
#include <sys/mount.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/xattr.h>

#ifndef BLKROSET
#define BLKROSET _IO(0x12, 93)
#endif

int File_Stat(const char *path, bool followLink, CFileStat &r)
{
  struct stat st;
  if ((followLink ? stat(path, &st) : lstat(path, &st)) != 0)
    return errno;
  r.Mode = (unsigned)st.st_mode;
  r.Uid = (unsigned)st.st_uid;
  r.Gid = (unsigned)st.st_gid;
  r.NumLinks = (unsigned long long)st.st_nlink;
  r.INode = (unsigned long long)st.st_ino;
  r.Size = (long long)st.st_size;
  r.MTime = (long long)st.st_mtim.tv_sec * 1000 + st.st_mtim.tv_nsec / 1000000;
  return 0;
}

int File_ReadLink(const char *path, std::string &target)
{
  char buf[PATH_MAX + 1];
  const ssize_t n = readlink(path, buf, sizeof(buf) - 1);
  if (n < 0)
    return errno;
  target.assign(buf, (size_t)n);
  return 0;
}

// CLinkDialog::OnButton_Link()
int File_Link(const char *path, const char *target, bool hardLink)
{
  if (hardLink)
    return link(target, path) == 0 ? 0 : errno;
  struct stat st;
  if (lstat(path, &st) != 0)
    return symlink(target, path) == 0 ? 0 : errno;
  if (!S_ISLNK(st.st_mode))
    return EEXIST;
  if (*target == 0)
    return unlink(path) == 0 ? 0 : errno;
  // the old link is replaced only after the new link was created
  std::string temp(path);
  temp += ".7ztmp";
  if (symlink(target, temp.c_str()) != 0)
    return errno;
  if (rename(temp.c_str(), path) != 0)
  {
    const int error = errno;
    unlink(temp.c_str());
    return error;
  }
  return 0;
}

// it calls (func) for item and for all items in directory. It returns first error, but it processes all items.

template <class T>
static int ForEach(const std::string &path, bool isRoot, bool recursive, T func)
{
  struct stat st;
  if (lstat(path.c_str(), &st) != 0)
    return errno;
  if (S_ISLNK(st.st_mode) && !isRoot)
    return 0;
  int res = 0;
  if (recursive && S_ISDIR(st.st_mode))
  {
    DIR *dir = opendir(path.c_str());
    if (!dir)
      res = errno;
    else
    {
      std::vector<std::string> names;
      while (const struct dirent *e = readdir(dir))
        if (strcmp(e->d_name, ".") != 0 && strcmp(e->d_name, "..") != 0)
          names.push_back(e->d_name);
      closedir(dir);
      std::string prefix = path;
      if (prefix.empty() || prefix[prefix.size() - 1] != '/')
        prefix += '/';
      for (const std::string &name : names)
      {
        const int r = ForEach(prefix + name, false, true, func);
        if (res == 0)
          res = r;
      }
    }
  }
  // directory is changed after its items, because new mode can block access to items
  const int r = func(path.c_str(), st, isRoot);
  return res != 0 ? res : r;
}

int File_Chmod(const char *path, unsigned mode, bool recursive, bool dirsNeedX)
{
  return ForEach(path, true, recursive, [=](const char *p, const struct stat &st, bool isRoot) -> int
  {
    unsigned m = mode & 07777;
    if (!isRoot || recursive)
    {
      if (S_ISDIR(st.st_mode))
      {
        if (dirsNeedX)
          m |= (m & 0444) >> 2;
      }
    }
    return chmod(p, (mode_t)m) == 0 ? 0 : errno;
  });
}

int File_Chown(const char *path, unsigned uid, unsigned gid, bool recursive)
{
  return ForEach(path, true, recursive, [=](const char *p, const struct stat &st, bool) -> int
  {
    if (lchown(p, (uid_t)uid, (gid_t)gid) != 0)
      return errno;
    // chown() clears these bits
    if ((st.st_mode & (S_ISUID | S_ISGID)) != 0 && S_ISREG(st.st_mode))
      if (chmod(p, st.st_mode & 07777) != 0)
        return errno;
    return 0;
  });
}

std::string File_OwnerName(unsigned id, bool isGroup)
{
  if (isGroup)
  {
    const struct group *g = getgrgid((gid_t)id);
    return g && g->gr_name ? g->gr_name : "";
  }
  const struct passwd *p = getpwuid((uid_t)id);
  return p && p->pw_name ? p->pw_name : "";
}

std::string File_SecurityContext(const char *path)
{
  char buf[512];
  const ssize_t n = lgetxattr(path, "security.selinux", buf, sizeof(buf) - 1);
  if (n <= 0)
    return std::string();
  buf[n] = 0;
  return buf;
}

int File_Read(const char *path, long long offset, size_t maxSize, std::vector<char> &data)
{
  data.clear();
  const int fd = open(path, O_RDONLY | O_CLOEXEC);
  if (fd < 0)
    return errno;
  int res = 0;
  if (offset != 0 && lseek(fd, (off_t)offset, SEEK_SET) < 0)
    res = errno;
  const size_t kStep = (size_t)1 << 16;
  while (res == 0 && data.size() < maxSize)
  {
    const size_t pos = data.size();
    const size_t rem = maxSize - pos;
    data.resize(pos + (rem < kStep ? rem : kStep));
    const ssize_t n = read(fd, data.data() + pos, data.size() - pos);
    if (n < 0)
    {
      data.resize(pos);
      if (errno == EINTR)
        continue;
      res = errno;
      break;
    }
    data.resize(pos + (size_t)n);
    if (n == 0)
      break;
  }
  close(fd);
  return res;
}

int File_Write(const char *path, const void *data, size_t size)
{
  const int fd = open(path, O_WRONLY | O_CREAT | O_CLOEXEC, 0666);
  if (fd < 0)
    return errno;
  int res = 0;
  struct stat st;
  if (fstat(fd, &st) != 0)
    res = errno;
  else if (S_ISREG(st.st_mode) && (unsigned long long)size > (unsigned long long)st.st_size)
  {
    // we check free space before we change the old data of file
    struct statvfs vfs;
    if (fstatvfs(fd, &vfs) == 0 && vfs.f_blocks != 0)
      if ((unsigned long long)vfs.f_bavail * vfs.f_frsize < (unsigned long long)size - (unsigned long long)st.st_size)
        res = ENOSPC;
  }
  const char *p = (const char *)data;
  size_t rem = size;
  while (res == 0 && rem != 0)
  {
    const ssize_t n = write(fd, p, rem);
    if (n < 0)
    {
      if (errno == EINTR)
        continue;
      res = errno;
      break;
    }
    p += n;
    rem -= (size_t)n;
  }
  // the end of old data is removed only after new data was written
  if (res == 0 && S_ISREG(st.st_mode))
  {
    if (ftruncate(fd, (off_t)size) != 0)
      res = errno;
    else
      fsync(fd);
  }
  if (close(fd) != 0 && res == 0)
    res = errno;
  return res;
}


struct CMount
{
  std::string Device;
  std::string Point;
  std::string Options;
};

static std::string Unescape(const char *s)
{
  std::string r;
  while (*s)
  {
    if (*s == '\\' && s[1] >= '0' && s[1] <= '3' && s[2] && s[3])
    {
      r += (char)(((s[1] - '0') << 6) | ((s[2] - '0') << 3) | (s[3] - '0'));
      s += 4;
    }
    else
      r += *s++;
  }
  return r;
}

static bool FindMount(const char *path, CMount &res)
{
  char real[PATH_MAX];
  if (!realpath(path, real))
    return false;
  const std::string s = real;
  FILE *f = fopen("/proc/self/mounts", "re");
  if (!f)
    return false;
  bool found = false;
  char *line = NULL;
  size_t size = 0;
  while (getline(&line, &size, f) > 0)
  {
    char *save = NULL;
    const char *device = strtok_r(line, " ", &save);
    const char *point = strtok_r(NULL, " ", &save);
    const char *type = strtok_r(NULL, " ", &save);
    const char *options = strtok_r(NULL, " ", &save);
    if (!device || !point || !type || !options)
      continue;
    const std::string p = Unescape(point);
    const bool isPrefix = p == "/" || (s.compare(0, p.size(), p) == 0 && (s.size() == p.size() || s[p.size()] == '/'));
    // the last record is used, if there are several mounts in same point
    if (!isPrefix || (found && p.size() < res.Point.size()))
      continue;
    res.Device = Unescape(device);
    res.Point = p;
    res.Options = options;
    found = true;
  }
  free(line);
  fclose(f);
  return found;
}

static bool HasOption(const std::string &options, const char *name)
{
  return ("," + options + ",").find(std::string(",") + name + ",") != std::string::npos;
}

int File_IsMountWritable(const char *path, std::string &mountPoint)
{
  CMount m;
  if (!FindMount(path, m))
    return -1;
  mountPoint = m.Point;
  return HasOption(m.Options, "ro") ? 0 : 1;
}

int File_Remount(const char *path, bool writable, std::string &mountPoint)
{
  CMount m;
  if (!FindMount(path, m))
    return ENOENT;
  mountPoint = m.Point;
  unsigned long flags = MS_REMOUNT;
  if (!writable)                           flags |= MS_RDONLY;
  if (HasOption(m.Options, "nosuid"))      flags |= MS_NOSUID;
  if (HasOption(m.Options, "nodev"))       flags |= MS_NODEV;
  if (HasOption(m.Options, "noexec"))      flags |= MS_NOEXEC;
  if (HasOption(m.Options, "noatime"))     flags |= MS_NOATIME;
  if (HasOption(m.Options, "nodiratime"))  flags |= MS_NODIRATIME;
  if (HasOption(m.Options, "relatime"))    flags |= MS_RELATIME;
  if (writable)
  {
    // block devices of system partitions are read-only also
    const int fd = open(m.Device.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd >= 0)
    {
      int off = 0;
      if (ioctl(fd, BLKROSET, &off) != 0) { /* mount() returns the error */ }
      close(fd);
    }
  }
  if (mount(m.Device.c_str(), m.Point.c_str(), NULL, flags, NULL) == 0)
    return 0;
  const int error = errno;
  // it works for bind mounts
  if (mount(NULL, m.Point.c_str(), NULL, flags | MS_BIND, NULL) == 0)
    return 0;
  return error;
}

int File_Space(const char *path, long long &total, long long &available)
{
  struct statvfs vfs;
  if (statvfs(path, &vfs) != 0)
    return errno;
  total = (long long)vfs.f_blocks * (long long)vfs.f_frsize;
  available = (long long)vfs.f_bavail * (long long)vfs.f_frsize;
  return 0;
}
