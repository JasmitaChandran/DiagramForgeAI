import { copyFileSync, writeFileSync } from 'node:fs'
copyFileSync('public/mark.svg', 'portfolio-dist/mark.svg')
copyFileSync('node_modules/@fontsource-variable/inter/LICENSE', 'portfolio-dist/inter-license.txt')
writeFileSync('portfolio-dist/.nojekyll', '')
