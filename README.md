# Noctube Android 🌙

Versão Android do Noctube, o baixador de vídeos/áudios do Diego.
App nativo em Kotlin (Views simples, sem Compose).

## O que faz (v0.4.4)

- Cola o link (botão de colar) ou recebe pelo **Compartilhar** de outro
  app (ex.: YouTube → Compartilhar → Noctube).
- **Qualquer site que o yt-dlp suporte, sem restrição artificial**
  (v0.4.0): nada de lista de sites permitidos/bloqueados — se o motor
  consegue baixar, o app baixa (o limite é técnico, ex.: DRM). Ao
  colar o link, um **selo reconhece o site** (YouTube, TikTok,
  Instagram, Facebook, X, Reddit, Twitch, Vimeo, SoundCloud,
  Bandcamp, Mixcloud, Dailymotion, Rumble, Bilibili, Bluesky,
  Archive.org, Globoplay, Kick, Odysee, Niconico, Streamable,
  Threads, Pinterest, Imgur, Audius, TED, YouTube Music) com cor e
  inicial próprias, sem baixar logo de terceiros; site desconhecido
  mostra o domínio limpo (ex.: "example.com"), sem tratar como erro.
  O selo também aparece na prévia, alimentado pelo `extractor_key`
  dos metadados. Erros e etapas usam o nome do site ("O SoundCloud
  recusou temporariamente", "Analisando o link do TikTok…").
- **Prévia e formatos genéricos**: título, autor, duração, miniatura
  e estimativa quando os metadados existem, para qualquer site; sem
  miniatura/duração/estimativa a prévia se adapta sem buracos. Os
  seletores de formato têm fallbacks em cascata (pede H.264/MP4, mas
  aceita o melhor disponível). Em site só de áudio (SoundCloud,
  Bandcamp, Mixcloud, Audius, YouTube Music), "Baixar vídeo" baixa o
  áudio com aviso discreto na prévia. Legendas só são tentadas onde
  fazem sentido (metadados indicam legenda ou site conhecido de
  vídeo), sempre best-effort.
- **Prévia antes de baixar**: miniatura, título, canal, duração e
  estimativa de tamanho do formato escolhido, para confirmar se é o
  vídeo certo. Se a prévia falhar, o download continua sem ela.
- **Jornada amigável, sem log de terminal**: uma etapa por vez numa
  área de status fixa, no mesmo lugar da barra de progresso — nada
  empilha nem empurra a tela ("Verificando dependências…",
  "Analisando o link…", "Verificando disponibilidade…", prévia,
  "Analisando compatibilidade do vídeo…", "Preparando o download…",
  barra dourada com %, MB, velocidade e tempo restante, "Juntando
  vídeo e áudio…" / "Convertendo para MP3…", "Salvando…",
  "Download concluído!" com abrir/compartilhar). O espaço da prévia
  fica reservado desde o início, então a miniatura entra sem mover
  o resto. O log técnico fica
  recolhido em "Ver detalhes técnicos", sanitizado, com botão de
  copiar diagnóstico.
- **Tela inicial de um toque**: só **Baixar vídeo** e **Baixar áudio**,
  cada um usando a configuração salva daquele tipo, com uma linha de
  resumo ("Vídeo: melhor qualidade · Áudio: MP3, melhor qualidade").
- **Configurar formato** com abas **Vídeo** e **Áudio** (como no
  desktop): atalhos rápidos (Melhor qualidade, MP4 compatível, até
  720p/480p; MP3, M4A), resolução, contêiner, codecs, qualidade de
  áudio, legendas e miniatura na capa — com aviso quando a combinação
  pode exigir conversão. As duas configurações ficam salvas no
  celular; "Restaurar padrões" volta vídeo = melhor qualidade e
  áudio = MP3 na melhor qualidade.
- **Download sobrevive fora da tela**: serviço em primeiro plano com
  notificação de progresso e cancelar pela notificação; girar a tela
  ou fechar o app não perde o download.
- Erros traduzidos por categoria (sem internet, vídeo indisponível,
  pede login, formato indisponível, sem espaço, YouTube recusou
  temporariamente…).
- Salva em **Downloads/Noctube**, só com o arquivo completo, tratando
  nome repetido e checando espaço livre antes de download grande.
- **Legendas best-effort** (v0.3.1): buscadas em etapa separada
  ("Buscando legendas…"), só em português (manual; automática como
  fallback), nunca no mesmo comando do vídeo. Se o YouTube recusar a
  legenda (ex.: HTTP 429), o download principal conclui normalmente e
  o sucesso avisa "As legendas não vieram desta vez." Em MKV (ou
  automático que resulte em MKV) a legenda é embutida; em MP4 vai como
  arquivo `.vtt` ao lado, em Downloads/Noctube.
- **Visual do mockup** (v0.3.2, aprovado pelo Diego): fundo de céu
  noturno estrelado roxo (`bg_sky.webp`, ~20 KB, desenhado
  programaticamente), lua crescente dourada com brilho em vetor
  (`ic_moon.xml`, também no ícone do app), fonte **Fredoka**
  (SemiBold/Bold, licença OFL em `docs/licenses/Fredoka-OFL.txt`) no
  título e nos botões, cartões translúcidos com elevação suave,
  prévia compacta com miniatura pequena à esquerda e informações à
  direita, e tudo numa tela sem rolar — cabeçalho, link, botões,
  resumo, prévia e status sempre visíveis. Sem textos de rodapé;
  só o "Ver detalhes técnicos" discreto.
- **Atualização pelo GitHub Releases** (v0.4.1): ao abrir, no máximo
  1x por dia e sem bloquear a tela, o app consulta a última release
  pública de `Dfirzen/noctube-android`. Havendo versão maior, um
  banner discreto sob o cabeçalho oferece **Atualizar** / **Depois**
  ("Depois" esconde aquela versão por 3 dias). "Atualizar" baixa o
  asset `.apk` com progresso, confere o tamanho com o informado pela
  API (só aceita URL de `github.com/Dfirzen/noctube-android`) e abre
  o instalador do Android — a pessoa só confirma, e a assinatura
  estável instala por cima mantendo tudo. Na primeira vez o Android
  pede autorizar "instalar apps desconhecidos" para o Noctube; o app
  explica e abre a tela certa das configurações. Sem internet,
  nada acontece (falha silenciosa). Quem está na v0.4.0 ainda não
  tem o verificador: a v0.4.1 chega manualmente uma última vez; daí
  em diante é automática.
- **Estrelas animadas sutis** (v0.4.2, teste): camada leve sobre o
  fundo estático com ~90 estrelinhas piscando devagar e derivando
  minimamente, algumas em cruz brilhando um pouco mais (as "três
  marias"). Pausa fora da tela, ~30fps e respeita animações
  desligadas no sistema (céu parado). Esta versão também é a prova
  do fluxo de atualização: quem está na v0.4.1 deve receber o banner
  quando a Release v0.4.2 for publicada.
- **Botão "Verificar atualizações"** (v0.4.3, com destaque de botão
  de verdade na v0.4.4 — pill roxa com borda dourada sob "Configurar
  formato") mostrando a versão atual
  ("↻ Noctube v0.4.4 · Verificar atualizações"). Tocar força a consulta
  ao GitHub Releases na hora, sem esperar a checagem diária, com
  retorno amigável: banner se houver versão nova, "Você já está na
  versão mais recente 🌙" ou aviso calmo se não der para verificar.
- **Motor que se cuida sozinho** (sem botão de atualizar): antes de
  baixar, a etapa "Verificando dependências…" confere quando o yt-dlp
  foi atualizado pela última vez. Se faz mais de 14 dias, atualiza ali
  mesmo com **rollback** (guarda a versão atual, testa a nova com um
  vídeo conhecido e volta atrás se falhar); se a atualização falhar,
  baixa com a versão atual. Se o YouTube recusar (403/429/PO token),
  atualiza uma vez e repete a operação antes de mostrar erro.

## Arquitetura

O app desktop é Electron + backend Python, que não roda no celular.
Aqui o motor é a biblioteca
[youtubedl-android](https://github.com/yausername/youtubedl-android)
(`io.github.junkfood02.youtubedl-android:library` + `:ffmpeg`, 0.18.1),
que embute yt-dlp + Python + FFmpeg no APK.

- `applicationId`: `com.dfirzen.noctube`, versão 0.4.4 (versionCode 10)
- minSdk 26, target/compileSdk 35, ABIs `arm64-v8a` e `armeabi-v7a`
- `FormatSpec.kt` — configuração de formato virando argumentos do
  yt-dlp, resumo e estimativa de tamanho.
- `Settings.kt` — configurações salvas de vídeo/áudio
  (SharedPreferences) e o `EngineUpdater`: verificação inteligente
  de dependências (14 dias), atualização com backup/teste/rollback e
  a data da última atualização.
- `SiteInfo.kt` — reconhecimento do site pelo host do link e pelo
  `extractor_key` (selo, cor, site só de áudio). Só apresentação:
  nunca bloqueia nem limita download.
- `VideoMeta.kt` — metadados genéricos da prévia
  (`--dump-single-json`: título, autor, duração, miniatura,
  `extractor_key`, presença de legendas) e miniatura via
  `HttpURLConnection` (sem biblioteca de imagem).
- `YtDlpEvents.kt` — parser dos eventos do yt-dlp separado da UI,
  sanitização do log e taxonomia de erros.
- `DownloadState.kt` — máquina de estados do job fora da Activity.
- `UpdateChecker.kt` — atualização do app pelo GitHub Releases
  (consulta 1x/dia + verificação manual pelo botão, banner, download
  do APK com conferência de tamanho, instalador via FileProvider).
- `DownloadService.kt` — serviço em primeiro plano dono do download;
  baixa numa pasta temporária do app e publica o arquivo completo em
  `Downloads/Noctube` via MediaStore (scoped storage, Android 10+),
  sem pedir permissão de armazenamento.
- `MainActivity.kt` — tela que só observa o estado do job.

## Como buildar

Pré-requisitos: JDK 17 e Android SDK (platform 35, build-tools 35.0.0).
Aponte o SDK em `local.properties` (`sdk.dir=...`) ou pela variável
`ANDROID_HOME`.

Assinatura debug estável: se existir
`../../../tools/noctube-debug.keystore` (relativo a `app/`) (fora do repositório, senha
padrão de debug), o build usa essa keystore e os APKs instalam por
cima um do outro. Sem ela, vale a debug padrão da máquina — e aí a
assinatura muda entre máquinas, exigindo desinstalar antes. Quem
buildar em outra máquina (Hermes) precisa de uma cópia dessa
keystore no mesmo caminho relativo.

```bash
./gradlew assembleDebug
# APK em app/build/outputs/apk/debug/app-debug.apk
```

## Limitações conhecidas

- Sem cookies/login: vídeos que exigem conta (privados, idade,
  membros) não baixam.
- Playlists baixam só o vídeo do link (`--no-playlist`).
- Sem fila nem histórico ainda (estão no roadmap).
- A estimativa de tamanho é aproximada ("cerca de"); o tamanho real
  aparece na barra durante o download.
- APK grande (yt-dlp + Python + FFmpeg embutidos, duas ABIs); split
  por ABI está no roadmap.
- Se o celular matar o processo do app à força (bateria agressiva),
  o download para; em uso normal o serviço em primeiro plano segura.
