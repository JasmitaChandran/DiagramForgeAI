import type { Service, State } from './services'

export function Status({ state }: { state: State }) {
  return <span className={'status ' + state}><i />{state}</span>
}

export function Glyph({ service }: { service: Service }) {
  return <span className={'glyph ' + service.id}><service.icon size={20} strokeWidth={1.9} /></span>
}
