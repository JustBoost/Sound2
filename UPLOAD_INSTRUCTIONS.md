# Как загрузить через браузер GitHub

1. Удали старые файлы или создай новый пустой репозиторий.
2. Загрузи в репозиторий все файлы и папки из этой папки, кроме ZIP-архива.
3. После загрузки на GitHub создай файл workflow вручную:
   - Add file -> Create new file
   - В поле имени файла напиши: `.github/workflows/build-apk.yml`
   - Открой локальный файл `github_workflows/build-apk.yml`
   - Скопируй его содержимое в GitHub
   - Нажми Commit changes
4. Перейди во вкладку Actions.
5. Запусти Build APK -> Run workflow.
6. После завершения скачай artifact с APK.

Папку `github_workflows` можно оставить в репозитории или удалить после создания `.github/workflows/build-apk.yml`.
