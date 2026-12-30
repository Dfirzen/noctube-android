# Noctube — Roadmap

> Atualizado em 28/12/2026, a partir do primeiro teste do Diego no celular,
> do protótipo HTML da nova jornada e da opinião técnica do Jarvis
> (Muse do Koori), pedida pelo Diego.

## Onde estamos

- **Desktop**: Electron/React + backend Python (yt-dlp), Windows e Linux/Bazzite,
  VAAPI na RX 7800 XT. PR de rebrand+Linux aguardando reteste de 4K e merge.
- **Android v0.1.0 (MVP testado em 28/12/2026)**: Kotlin nativo (Views),
  youtubedl-android 0.18.1 + FFmpeg embutidos. Colar link, receber pelo
  Compartilhar, formatos (melhor MP4/720p/480p/MP3/M4A), progresso, cancelar,
  salvar em Downloads/Noctube, atualizar yt-dlp. Diego instalou e baixou um
  vídeo de 200 MB com sucesso — o motor está validado.
- **Protótipo HTML da nova jornada**: aprovado pelo Diego no teste de 28/12
  ("fica bom"), com um pedido de ajuste (configuração de formato, abaixo).
  Depois ele aprovou também a versão com prévia/miniatura ("Nossa ficou
  lindo!") e mandou converter para o app.
- **Android v0.2.0 (testada pelo Diego em 28/12/2026: funcionou muito bem,
  prévia certinha)**: jornada amigável sem log cru, prévia com
  miniatura/título/canal/duração/estimativa, presets honestos +
  configuração de formato, serviço em primeiro plano com notificação e
  cancelar, erros por categoria, atualização do yt-dlp com rollback.
- **Android v0.3.0 (testada pelo Diego em 28/12/2026)**: tela inicial
  só com Baixar vídeo/Baixar áudio + linha de resumo, Configurar
  formato em abas Vídeo/Áudio com as duas configurações salvas,
  verificação inteligente de dependências (sem botão de atualizar;
  >14 dias atualiza com rollback, recusa do YouTube atualiza e repete
  uma vez) e jornada em área de status fixa, uma etapa por vez.
  Instalação exigiu desinstalar a v0.2.0 (assinatura debug não era
  estável entre builds). No teste, a prévia funcionou, mas o download
  com legendas morreu: HTTP 429 na legenda em português abortou o
  comando inteiro — não era bloqueio do vídeo.
- **Android v0.3.1 (testada e aprovada pelo Diego em 28/12/2026:
  "Download concluído!" no Retro Racing, tudo numa tela)**: legendas
  em etapa separada best-effort, só pt (manual; automática como
  fallback), falha de legenda nunca derruba o download nem dispara
  atualização do motor; layout mais compacto; keystore debug estável
  em `workspace/tools` (a troca da v0.3.0 exigiu desinstalar uma vez).
- **Android v0.3.2 (testada e aprovada pelo Diego em 29/12/2026:
  "Haaaaaaaa foi", céu estrelado e download concluído numa tela)**:
  visual do mockup aprovado pelo Diego — céu estrelado de fundo
  (asset leve ~20 KB), lua dourada com brilho em vetor (topo e
  ícone), fonte Fredoka (OFL) no título/botões, cartões
  translúcidos com elevação, prévia compacta com miniatura pequena
  à esquerda, sem textos de rodapé, tudo numa tela. Só visual;
  comportamento igual ao da v0.3.1. Instala por cima da v0.3.1
  (mesma assinatura estável).
- **Android v0.4.0 (implementada em 29/12/2026, aguardando teste)**:
  reconhecimento de site com selo (host do link + `extractor_key`),
  nenhuma restrição artificial de site/conteúdo além de limite
  técnico (DRM) — direção do Diego; prévia e formatos genéricos com
  fallbacks para qualquer link do yt-dlp; site só de áudio baixa o
  áudio com aviso; legendas só onde fazem sentido; erros/etapas com
  o nome do site. Instala por cima da v0.3.2 (mesma assinatura).
  Testada pelo Diego e compartilhada com os amigos (29/12/2026:
  todo mundo amou; pediram iPhone — sem Mac, não vai rolar).
  Repositório público `Dfirzen/noctube-android` completo no GitHub
  (código via Kaguya, binários via Hermes).
- **Android v0.4.1 (implementada em 29/12/2026, aguardando teste)**:
  verificador de atualização pelo GitHub Releases — consulta
  silenciosa 1x/dia ao abrir, banner discreto "Nova versão do
  Noctube disponível 🌙" com Atualizar/Depois (adiar esconde a
  versão por 3 dias), download do asset .apk com progresso e
  conferência de tamanho, instalador do Android via FileProvider,
  orientação para autorizar "instalar apps desconhecidos". Só
  aceita asset de `github.com/Dfirzen/noctube-android`; sem token.
  Quem está na v0.4.0 recebe a v0.4.1 manualmente uma última vez;
  da v0.4.1 em diante a atualização é automática. Instala por cima
  da v0.4.0 (mesma assinatura). Publicada como Release e instalada
  no celular do Diego em 29/12/2026.
- **Android v0.4.2 (implementada em 29/12/2026, aguardando teste)**:
  teste sutil de estrelas animadas — camada Canvas leve (~90
  estrelas, piscar senoidal, deriva mínima, algumas em cruz tipo
  "três marias") atrás do conteúdo, pausa fora da tela, ~30fps,
  respeita animações desligadas no sistema. Bump pequeno de
  propósito: provar o fluxo de atualização pelo GitHub Releases
  (banner na v0.4.1 → Atualizar → instala por cima). Instala por
  cima da v0.4.1 (mesma assinatura). Release publicada em
  29/12/2026; o banner não apareceu no dia seguinte de manhã
  porque a consulta diária já tinha rodado antes da Release —
  comportamento esperado, que motivou o botão manual da v0.4.3.
- **Android v0.4.3 (implementada em 30/12/2026, aguardando teste)**:
  botão discreto "Verificar atualizações" sob "Configurar formato",
  com a versão atual visível ("Noctube v0.4.3 · Verificar
  atualizações"). Força a consulta ao GitHub Releases na hora
  (ignora o limite diário e o "Depois", atualiza o registro da
  última consulta) com três retornos amigáveis: banner de nova
  versão, "Você já está na versão mais recente 🌙" ou aviso calmo
  de falha. Instala por cima da v0.4.2 (mesma assinatura).
- **Android v0.4.4 (30/12/2026)**: o "Verificar atualizações" ganhou
  destaque de botão de verdade (pill roxa elevada, borda dourada,
  ícone ↻, área de toque de 44dp) — feedback do Diego de que a
  versão anterior parecia um link simbólico e podia passar
  despercebida. Mesma coisa no desktop (v2.1.1). Publicar as duas
  Releases e provar o ciclo clicando nos apps atuais.

## Princípios (validados com o Jarvis)

- Kotlin nativo foi a rota certa: o coração é processo nativo (yt-dlp, FFmpeg,
  intent de compartilhamento, MediaStore, cancelamento), não a tela.
  Capacitor/Flutter exigiriam ponte Kotlin de qualquer forma; Chaquopy, não.
- Proteger a arquitetura: interface do motor de download, parser de eventos do
  yt-dlp separado da tela, máquina de estados do job.
- Entre desktop e Android, compartilhar especificação, presets, taxonomia de
  erros, textos das etapas e tokens de design — não código de tela.
- Log cru é diagnóstico, não jornada de usuário.
- Honestidade na jornada: nada de porcentagem inventada; a barra só anda com
  número real; sem tamanho total, mostrar MB baixados; velocidade/tempo com
  média móvel.

## Paleta definida

| Papel | Cor |
|---|---|
| Fundo noite | `#0B0714` |
| Superfície/cartões | `#1B1230` |
| Superfície elevada | `#2A1B47` |
| Primária roxa | `#7C3AED` |
| Primária clara | `#9D6BFF` |
| Dourado da lua (destaque/progresso) | `#F5C451` |
| Texto principal | `#F4F0FF` |
| Texto secundário | `#B8A9D9` |
| Sucesso | `#34D399` |
| Erro | `#F87171` |
| Borda | `#3B2A63` |

## Jornada do usuário (sem log técnico)

1. Link recebido → "Analisando o link…"
2. "Verificando disponibilidade…" (extração; indicador indeterminado)
3. Título, miniatura e duração assim que existirem
4. "Analisando compatibilidade do vídeo…" / escolhendo o melhor formato
5. "Preparando o download…"
6. Baixando o vídeo: barra dourada com %, MB, velocidade, tempo restante
7. Baixando o áudio, se a trilha for separada
8. "Juntando vídeo e áudio…" ou "Convertendo para MP3…"
9. "Salvando…" → "Download concluído!" com abrir/compartilhar

Detalhes técnicos recolhidos (fechados por padrão), principalmente no erro:
versão do app e do yt-dlp, formato escolhido, últimas linhas do log
sanitizadas (sem cookie, token ou URL assinada) e botão de copiar diagnóstico.

Erros traduzidos por categoria: sem internet, indisponível/privado,
idade/login, formato indisponível, sem espaço, cancelado e "YouTube recusou
temporariamente" (sugerir atualizar o yt-dlp e tentar de novo).

## Formato: simples por padrão, configuração para quem quer (pedido do Diego)

- Padrão simples continua: Melhor vídeo, 720p, 480p, MP3, M4A.
- Adicionar uma **configuração de formato** como a do desktop, para quem quer
  escolher: resolução máxima, contêiner (MP4/MKV/WebM), codec de vídeo/áudio,
  qualidade de áudio etc. — escondida atrás de um "Configurar formato" /
  engrenagem, sem poluir a tela inicial.
- Honestidade dos presets (alerta do Jarvis): "melhor MP4" é traiçoeiro — a
  melhor qualidade muitas vezes não cabe bem em MP4 sem transcodificar, e
  transcodificar no celular é lento e esquenta. Separar **"Melhor qualidade"**
  (pode gerar outro contêiner) de **"MP4 compatível"** (sem reencode).
  MP3 custa conversão; M4A muitas vezes é só copiar o áudio.

## Prioridades

### v0.4 — qualquer site, com selo ✅ implementada (aguardando teste)

1. ✅ **Reconhecimento de site** (`SiteInfo.kt`): tabela host→nome
   amigável com cor/inicial (sem logo de terceiros), selo ao colar o
   link e na prévia (via `extractor_key`); desconhecido mostra o
   domínio limpo. Só apresentação, nunca bloqueia.
2. ✅ **Sem restrição artificial**: nenhum allowlist/blocklist; se o
   yt-dlp baixa, o app baixa. Limite é técnico (DRM, login).
3. ✅ **Prévia/formatos genéricos**: metadados genéricos com
   fallbacks (miniatura da lista `thumbnails`, autor, duração
   fracionária, estimativa sem duração), seletores com cascata até
   `bv*+ba/b`, site só de áudio baixa o áudio com aviso, legendas só
   onde há legenda ou site conhecido de vídeo.
4. ✅ **Mensagens com o nome do site** e nova tentativa automática
   (atualiza o motor e repete) para recusa temporária de qualquer
   site, não só do YouTube.

### v0.3.2 — visual do mockup ✅ implementada e testada

1. ✅ **Assets separados e leves**: `bg_sky.webp` (~20 KB),
   `ic_moon.xml` vetorial com degradê/brilho, Fredoka SemiBold/Bold
   em `res/font` (OFL, licença em `docs/licenses/`).
2. ✅ **Layout do mockup**: cabeçalho com lua + título na fonte nova,
   prévia compacta (miniatura pequena à esquerda), cartão de status
   com % à direita e Cancelar com borda completa, sem rodapés.
3. ✅ **Assinatura estável conferida**: mesmo certificado da v0.3.1,
   instala por cima.

### v0.3.1 — legenda não derruba download + layout enxuto ✅ implementada e testada

1. ✅ **Legendas best-effort em etapa separada**, só pt (manual,
   automática como fallback), embutidas em MKV ou arquivo ao lado em
   MP4; falha de legenda vira aviso discreto no sucesso.
2. ✅ **Taxonomia**: erro só de legenda não é "YouTube recusou" nem
   dispara atualização + nova tentativa.
3. ✅ **Layout compacto**: tudo numa tela durante o download.
4. ✅ **Assinatura debug estável** via keystore fora do repositório.

### v0.3 — tela de um toque + motor inteligente ✅ implementada e testada

1. ✅ **Tela inicial simplificada**: fora os seis cartões de preset e o
   botão de atualizar; **Baixar vídeo** e **Baixar áudio** usando a
   configuração salva de cada tipo, linha única de resumo e rodapé
   "Motor de download atualizado há X dias".
2. ✅ **Configurar formato em abas Vídeo/Áudio**, atalhos rápidos nas
   duas, configurações persistentes (sobrevivem a fechar o app) e
   "Restaurar padrões".
3. ✅ **Verificação inteligente de dependências**: etapa
   "Verificando dependências…" antes de baixar; ≤14 dias passa
   rapidinho, >14 dias atualiza com backup/teste/rollback sem
   bloquear se falhar; recusa do YouTube (403/429/PO token) atualiza
   uma vez e repete a operação.
4. ✅ **Jornada em área de status fixa**: uma etapa por vez no lugar
   da barra, sem checklist empilhando; espaço da prévia reservado.

### v0.2 — jornada + sobrevivência ✅ implementada e testada pelo Diego

1. ✅ **Jornada amigável** do protótipo convertida para o app (etapas, barra,
   erro amigável, detalhes recolhidos) com a paleta definida.
2. ✅ **Download sobreviver fora da tela**: serviço em primeiro plano com
   notificação (progresso + cancelar pela notificação); estado sobrevivendo a
   girar a tela e sair do app. (Prioridade nº 1 do Jarvis.)
3. ✅ **Prévia antes de baixar**: título, miniatura, duração e estimativa de
   tamanho, junto da honestidade dos presets e da configuração de formato.
4. ✅ **Taxonomia de erros** com detalhes recolhidos; **atualização do yt-dlp
   com rollback** (guarda a versão atual, testa a nova com vídeo conhecido e
   volta atrás se falhar), nunca no meio de um download.

### Depois

5. Histórico simples de downloads.
6. Fila de downloads.
7. Split de APK por ABI (arm64 primeiro) — ganho fácil de distribuição,
   pode andar em paralelo.

### Por último (risco/manutenção)

8. Cookies/login (credencial: cifrar com Android Keystore, nunca logar,
   sair apagando tudo, expiração como erro amigável).
9. Playlists completas.
10. ~~Multiplataforma (TikTok/Instagram/X/Twitch) e detecção automática de link
    colado~~ — feito na v0.4.0 (reconhecimento de site + genérico).

## Armadilhas no radar

- **Cliente do player / PO token**: o YouTube muda comportamento por cliente;
  formato fácil hoje pode vir com 403 ou throttling amanhã. Não fixar um
  cliente sem plano B; registrar a versão do yt-dlp em todo diagnóstico;
  manter vídeos de teste para depois de cada atualização.
- **Armazenamento**: baixar para a área do app e só publicar em
  Downloads/Noctube com o arquivo completo; sanitizar nome, tratar colisão,
  checar espaço livre antes de download grande.
- **Build/distribuição**: APK por ABI; alinhamento das libs nativas para
  páginas de 16 KB; chave de assinatura com backup fora do repositório;
  versionCode disciplinado. Play Store provavelmente rejeita baixador de
  YouTube — distribuição por APK/GitHub para quem o Diego escolher.
- **Testar os estados feios** no protótipo e no app: título gigante, erro,
  download longo, tela estreita — não só o caminho feliz.

## Fluxo de trabalho

- Kaguya desenvolve (código no repositório privado `Dfirzen/noctube`,
  branch/PR do Android após o feedback do protótipo).
- Hermes (agente local no PC Bazzite do Diego) gera o APK lá, com roteiro
  curto e linear; Diego instala e testa no celular.
- Feedback de jornada sempre primeiro em protótipo HTML, barato de mudar,
  antes de converter para o app.
