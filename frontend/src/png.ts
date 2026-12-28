import { svg } from './documentEngine'
import type { Graph } from './graph'
import { download } from './state'

export async function rasterize(image: string) {
  const url = URL.createObjectURL(new Blob([image], { type: 'image/svg+xml' }))
  try {
    const picture = new Image()
    picture.src = url
    await picture.decode()
    const canvas = document.createElement('canvas')
    canvas.width = picture.naturalWidth * 2
    canvas.height = picture.naturalHeight * 2
    const context = canvas.getContext('2d')
    if (!context) throw new Error('Canvas rendering is unavailable.')
    context.drawImage(picture, 0, 0, canvas.width, canvas.height)
    return await new Promise<Blob>((resolve, reject) =>
      canvas.toBlob(
        (blob) => (blob ? resolve(blob) : reject(new Error('Could not encode the diagram.'))),
        'image/png',
      ),
    )
  } finally {
    URL.revokeObjectURL(url)
  }
}

export async function downloadPng(name: string, graph: Graph, kind: 'version' | 'draft' | 'proposal' | 'example', id = '') {
  const caption = {
    version: 'Architecture version ' + id,
    draft: 'Draft based on ' + id,
    proposal: 'AI proposal · Awaiting review',
    example: 'Portfolio example · Local draft',
  }[kind]
  const base = name.replace(/[^a-zA-Z0-9_-]+/g, '-').slice(0, 80) || 'architecture'
  const image = svg({ name, graph, id }, caption)
  download([base, kind, id].filter(Boolean).join('-') + '.png', await rasterize(image))
}
