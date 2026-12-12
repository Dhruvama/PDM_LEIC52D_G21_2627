# DroidMentor — Checklist dos testes manuais

Cada membro corre esta checklist **no seu dispositivo ou emulador** antes da entrega, e marca o
resultado na sua coluna: ✅ passou · ❌ falhou (anotar em *Problemas encontrados*) · ➖ não se aplica.

| | Dhruva | João | Paulo |
|---|---|---|---|
| Dispositivo / emulador | | | |
| Versão do Android (API) | | | |
| Data | | | |

## Preparação

- Instalar a versão a testar (`Run 'app'` ou `./gradlew installDebug`).
- Ter uma **chave do Gemini válida** e uma **inválida** (por exemplo, a válida com um caractere trocado).
- No modelo, usar **Flash**: o plano gratuito do Pro tem limites muito baixos e dá 429 quase logo.

### Como provocar cada situação

| Situação | Como |
|---|---|
| Offline | Ativar o **modo de voo** (ou desligar Wi-Fi e dados). No emulador: *Extended controls → Cellular → Data status: Denied* e desligar o Wi-Fi |
| Rotação | Ativar a rotação automática e rodar o dispositivo (no emulador, os botões de rodar da barra lateral) |
| Morte do processo (pelo sistema) | Pôr a app em segundo plano (botão Home) e correr `adb shell am kill isel.pdm.droidmentor`. Depois, voltar à app pelos recentes |
| Atividades destruídas ao sair | *Opções de programador → Não manter atividades* (desligar no fim) |
| App terminada pelo utilizador | Fechar a app nos recentes (deslizar), ou `adb shell am force-stop isel.pdm.droidmentor` |
| Ver os logs | Logcat do Android Studio, filtrado por `DroidMentor` |

---

## 1. Arranque e navegação

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 1.1 | Primeira instalação (ou *Limpar dados*), abrir a app | Abre no **Title** | | | |
| 1.2 | No Title, tocar em cada opção e voltar com o botão *back* | Abrem **Histórico**, **Definições** e **Sobre**, e o *back* volta sempre ao Title | | | |
| 1.3 | Title → *Iniciar uma conversa* → *back* | Abre um chat novo, e o *back* volta ao Title | | | |
| 1.4 | Histórico → abrir uma conversa → *back* | Abre essa conversa, e o *back* volta ao Histórico | | | |
| 1.5 | Estar numa conversa **com mensagens** e fechar a app nos recentes. Voltar a abri-la | Abre **diretamente nessa conversa**, sem passar pelo Title | | | |
| 1.6 | Estar numa conversa, sair dela com o *back* até ao Title e fechar a app. Voltar a abri-la | Abre no **Title**, porque o utilizador saiu da conversa | | | |
| 1.7 | Repetir o 1.5, mas antes de fechar apagar essa conversa no Histórico | Abre no **Title** e não dá erro | | | |
| 1.8 | Num chat novo, **sem enviar nada**, fechar a app. Voltar a abri-la | Abre no **Title**, porque o chat ainda não existe | | | |
| 1.9 | Sobre → *Ver código no GitHub* | Abre o repositório no browser | | | |

## 2. Definições e chave da API

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 2.1 | Colar uma chave **válida** | Mostra *A verificar a chave…* e depois *Chave aceite pelo Gemini.* | | | |
| 2.2 | Colar uma chave **inválida** | Mostra *O Gemini rejeitou esta chave…* | | | |
| 2.3 | Com a chave preenchida e **offline**, tocar em *Verificar chave* | Mostra *Não foi possível contactar o Gemini…*. A chave continua guardada | | | |
| 2.4 | Apagar a chave toda | O estado da validação desaparece e a chave deixa de estar guardada | | | |
| 2.5 | Mudar o modelo, o nível, os exemplos de código e as respostas curtas. Sair e voltar às Definições | Os valores mantêm-se | | | |
| 2.6 | Repetir o 2.5 e depois fechar a app nos recentes e reabri-la | Os valores mantêm-se | | | |
| 2.7 | *Mostrar* / *Ocultar* a chave | A chave aparece e volta a ficar escondida | | | |
| 2.8 | *Obter uma chave ↗* | Abre a página das chaves do Google AI Studio | | | |

## 3. Cores e tema

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 3.1 | Escolher um dos *Temas prontos* | A app muda de cores de imediato, em todos os ecrãs | | | |
| 3.2 | *Cores personalizadas*: mudar uma cor e tocar em *Concluído* | A cor fica aplicada, também depois de reabrir a app | | | |
| 3.3 | Mudar cores **sem** tocar em *Concluído* e sair do ecrã | Mantém as cores que estavam guardadas antes | | | |
| 3.4 | *Usar cores do sistema* | Volta às cores do sistema | | | |

## 4. Conversa ativa

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 4.1 | Enviar uma pergunta | Aparece *O Mentor está a pensar…* e a resposta vai surgindo aos poucos | | | |
| 4.2 | Enviar uma segunda pergunta que dependa da primeira (por exemplo, *"e em Compose?"*) | A resposta tem em conta a conversa anterior | | | |
| 4.3 | A primeira mensagem de um chat novo | A conversa aparece no Histórico com o título tirado dessa mensagem | | | |
| 4.4 | Editar uma mensagem **do meio** da conversa e reenviá-la | Aparece o aviso *As mensagens seguintes vão ser substituídas.* As seguintes são apagadas e chega uma resposta nova | | | |
| 4.5 | Começar a editar e tocar em *Cancelar edição* | A conversa fica como estava | | | |
| 4.6 | *Gerar novamente* na última resposta | A resposta é substituída por uma nova | | | |
| 4.7 | *Copiar* numa resposta | O texto fica na área de transferência | | | |
| 4.8 | Pedir código ao mentor e tocar em *Expandir código* | Abre o código em ecrã inteiro, e *Fechar* volta à conversa | | | |
| 4.9 | Enquanto a resposta chega, sair do chat e voltar | A resposta continua e fica completa | | | |

## 5. Imagens (requisito opcional)

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 5.1 | *Anexar imagem* da galeria e enviar com uma pergunta sobre ela | A imagem aparece na mensagem e o mentor responde sobre ela | | | |
| 5.2 | *Tirar fotografia* e enviar | Idem | | | |
| 5.3 | Anexar uma imagem e tocar em *Remover anexo* | O anexo desaparece | | | |
| 5.4 | Fechar e reabrir a app, e abrir essa conversa | As imagens continuam a aparecer | | | |
| 5.5 | Apagar a imagem original da galeria e reabrir a conversa | A imagem continua a aparecer, porque a app guarda uma cópia | | | |

## 6. Offline

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 6.1 | Ficar offline e abrir uma conversa antiga | A conversa lê-se toda, e aparece o banner *Estás offline…* | | | |
| 6.2 | Offline, tentar escrever ou enviar | O campo mostra *Offline — liga-te para perguntar* e o envio fica bloqueado | | | |
| 6.3 | Offline, abrir o Histórico e pesquisar | A lista e a pesquisa funcionam | | | |
| 6.4 | Voltar a ficar online com a conversa aberta | O banner desaparece e o envio volta a funcionar, sem reabrir o ecrã | | | |
| 6.5 | Perder a rede **enquanto** a resposta chega | Aparece um erro com *Tentar novamente* e a app não crasha | | | |

## 7. Erros do Gemini

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 7.1 | Guardar uma chave inválida e enviar uma mensagem | *A tua chave da API do Gemini foi rejeitada. Verifica-a nas Definições.* | | | |
| 7.2 | Sem chave nenhuma, enviar uma mensagem | Mensagem de chave rejeitada, a indicar as Definições | | | |
| 7.3 | Escolher o modelo **Pro** com uma chave gratuita e enviar várias mensagens seguidas | Ao chegar ao limite: *Demasiados pedidos…* (429) | | | |
| 7.4 | Num erro, tocar em *Tentar novamente* | O pedido é repetido | | | |
| 7.5 | Num erro, tocar em *Dispensar* | O banner desaparece | | | |
| 7.6 | Em todos os casos acima | A app **nunca crasha** | | | |

## 8. Histórico

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 8.1 | Sem conversas | Mostra *Começa a tua primeira conversa* | | | |
| 8.2 | Pesquisar uma palavra do título ou da última mensagem | Só aparecem as conversas que a contêm | | | |
| 8.3 | Pesquisar algo que não existe | *Sem resultados para "…"* | | | |
| 8.4 | Apagar uma conversa e confirmar | Desaparece e aparece *Conversa apagada* com *Desfazer* | | | |
| 8.5 | *Desfazer* logo a seguir | A conversa volta | | | |
| 8.6 | Apagar uma conversa e cancelar o diálogo | A conversa fica | | | |
| 8.7 | *Nova conversa* | Abre um chat novo | | | |

## 9. Rotação (mudanças de configuração)

Em cada caso, rodar **duas vezes** (retrato → paisagem → retrato).

| # | Estado antes de rodar | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 9.1 | Conversa com texto escrito no campo, ainda por enviar | O texto continua lá | | | |
| 9.2 | Conversa **enquanto a resposta chega** | A resposta continua e **não é pedida de novo** | | | |
| 9.3 | Conversa em modo de edição de uma mensagem | Continua em modo de edição, com o texto | | | |
| 9.4 | Conversa com uma imagem anexada, ainda por enviar | O anexo continua | | | |
| 9.5 | Histórico com uma pesquisa escrita | A pesquisa e os resultados mantêm-se | | | |
| 9.6 | Definições enquanto se editam cores (sem *Concluído*) | As cores em edição mantêm-se | | | |
| 9.7 | Definições durante *A verificar a chave…* | A verificação termina e mostra o resultado | | | |
| 9.8 | Banner de erro visível na conversa | O banner continua | | | |
| 9.9 | Sobre e Title | Nada se perde e a disposição adapta-se | | | |

## 10. Morte do processo

Usar `adb shell am kill isel.pdm.droidmentor` com a app em segundo plano, e depois voltar a ela
pelos recentes. Repetir também com *Não manter atividades* ligado.

| # | Estado antes de matar | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 10.1 | Numa conversa com mensagens | Volta a essa conversa, com todas as mensagens | | | |
| 10.2 | No Histórico, com uma pesquisa escrita | Volta ao Histórico com a pesquisa | | | |
| 10.3 | Nas Definições | Volta às Definições, com os valores guardados | | | |
| 10.4 | Numa conversa, com texto escrito no campo | Volta à conversa (anotar se o texto se mantém) | | | |
| 10.5 | Com a câmara aberta para tirar uma foto (com *Não manter atividades*) | Ao voltar da câmara, a foto fica anexada e a app não crasha | | | |
| 10.6 | Em qualquer ecrã | A app **nunca crasha** ao voltar | | | |

## 11. Segurança da chave (opcional, precisa de conta Google no dispositivo)

| # | Passos | Resultado esperado | Dhruva | João | Paulo |
|---|---|---|---|---|---|
| 11.1 | Guardar uma chave e fazer `adb shell bmgr backupnow isel.pdm.droidmentor`. Desinstalar e voltar a instalar a app | As conversas podem voltar, mas a **chave não**: as Definições ficam sem chave | | | |
| 11.2 | Ver o Logcat durante os testes de envio e de validação | A chave **nunca aparece** nos logs nem nos URLs | | | |

---

## Problemas encontrados

| # do teste | Quem | Dispositivo | O que aconteceu | Corrigido? |
|---|---|---|---|---|
| | | | | |
