// Files and whole folders from a drop or a file picker, with their folder paths.

import { MAX_DROPPED_FILES, type DroppedFile } from './ownerPacks'

const asFile = (entry: FileSystemFileEntry) => new Promise<File>((ok, no) => entry.file(ok, no))
const nextEntries = (reader: FileSystemDirectoryReader) => new Promise<FileSystemEntry[]>((ok, no) => reader.readEntries(ok, no))

async function walk(entry: FileSystemEntry, out: DroppedFile[]): Promise<void> {
  if (out.length > MAX_DROPPED_FILES) return // groupDrop refuses it with a clear message
  if (entry.isFile) {
    out.push({ path: entry.fullPath.replace(/^\//, ''), file: await asFile(entry as FileSystemFileEntry) })
  } else if (entry.isDirectory) {
    const reader = (entry as FileSystemDirectoryEntry).createReader()
    // readEntries answers in parts, and an empty part means the folder is done.
    for (let part = await nextEntries(reader); part.length; part = await nextEntries(reader)) {
      for (const child of part) await walk(child, out)
    }
  }
}

export async function filesFromDrop(data: DataTransfer): Promise<DroppedFile[]> {
  // The browser empties the drop after this tick, so the entries are taken before the first await.
  const entries = [...data.items].map((item) => item.webkitGetAsEntry?.()).filter((e): e is FileSystemEntry => !!e)
  const plain = [...data.files]
  if (!entries.length) return filesFromPicker(plain)
  const out: DroppedFile[] = []
  for (const entry of entries) await walk(entry, out)
  return out
}

export function filesFromPicker(files: File[]): DroppedFile[] {
  return files.map((file) => ({ path: file.webkitRelativePath || file.name, file }))
}
