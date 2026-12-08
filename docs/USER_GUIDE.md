# Manual — EstudioAudio / WaveLab

## Gravar em três passos

1. **Configurar sessão** (opcional): marque as observações desejadas.
2. **REC**: confirme a captação e autorize o microfone, quando solicitado. Após a primeira autorização, toque REC novamente.
3. **Parar**: encerra e guarda o PCM original privado; o CSV WaveLab existente acompanha a captura.

Os controles REC, Parar, Ouvir e Parar som ficam fixos acima da área rolável. O espectro permanece na tela principal. Ouvir reproduz o último áudio tratado; Parar som interrompe reprodução/solicita cancelamento acústico. Não há reprodução automática.

## Níveis de uso

| Nível | Configuração inicial sugerida |
|---|---|
| Simples | Espectro relativo |
| Intermediário | Espectro e descritores acústicos |
| Avançado | Acrescenta boca 3D (metáfora do envelope) |
| Expert / pesquisador | Mesmo perfil inicial, com seleção explícita de movimento e acesso ao estudo controlado em Avançado |

A observação de movimento exige seleção explícita, inicia com REC e termina com a captura. Não existe segunda gravação. Os níveis são presets de visualização, não categorias de precisão ou identidade.

## Avançado

Tratamento do último original, importação, perfil de processamento, entradas e saídas, exportação PCM/CSV, painel técnico, narração, laboratório de timbre, instrumentos, estudo controlado, calibração relativa e provas. A versão tratada Ogg/Opus vai à biblioteca de mídia mediante confirmação; o original permanece privado. Exportação e compartilhamento são explícitos.

## Timbre e voz

O painel exibe a banda de maior amplitude entre seis bandas Goertzel, RMS e pico relativos da mesma janela PCM. Não é estimador F0, reconhecimento de locutor ou classificador de voz. O laboratório WAV continua separado, com descritores de energia e cruzamentos de zero; nenhum perfil de referência é aplicado à síntese. A voz-guia usa somente o sintetizador robótico, com modulação fixa por portadora quadrada de 1 kHz no núcleo C, ganho de 3/4 e estado existente. Percepção de metalização, inteligibilidade e não confusão com voz humana exigem teste físico. Nenhuma clonagem ou deepfake.

## Estudo científico

WaveLab controlado: dez tomadas, dois blocos, silêncio, sham, 250/1000/4000 Hz; pré/durante/pós, PCM e sensores; sensores, energia/temperatura e rádio/GNSS passivos selecionáveis em Configurar estudo. Histórico até 20 estudos e oito CSV com manifesto. Defasagem observacional não é sincronização física; associação não prova causalidade. Dados ausentes permanecem TOKEN_VAZIO. CAL mede referência/resposta relativa CFR, não SPL absoluto. A sobreposição de movimento ao vivo é visual, não um novo relatório conjunto persistido.

## Segurança

Capte outras pessoas apenas com autorização; menores com responsável. Em testes acústicos, retire fones, mantenha volume baixo e distância do ouvido; interrompa diante de desconforto. Inventário de saída conservador pode bloquear aparelhos. Revise metadados e vozes antes de exportar. Nenhum upload automático.

Estado deste sucessor: IMPLEMENTED_UNTESTED até CI exata; dispositivo, acessibilidade assistiva, desempenho e percepção da voz: NOT_RUN. Consulte [registro anterior](receipts/INCLUSIVE_STUDIO_20261202.md).
