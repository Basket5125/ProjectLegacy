# Publish: your own repository

A repository is a folder on any web server: a signed list (`index.json` + `index.json.sig`), the packages and
their icons. GitHub hosts one for free. Users add its address in PLE and get your updates automatically.

## 1. Create the repository folder

```sh
ple repo init ~/my-repo --name "Your Name's tweaks" --description "Old apps I brought back" --key ~/.ple/keys/me.key
cp ~/.ple/keys/me.pub ~/my-repo/
```

`me.pub` goes into the repository so users can trust your key. **Never** copy `me.key` there.

## 2. Add your tweaks

```sh
ple pack oldweather --key ~/.ple/keys/me.key
ple repo add ~/my-repo oldweather/build/ple/com.yourname.oldweather-0.1.0.ple
ple repo list ~/my-repo
```

`ple repo add` checks the package, copies it to `packages/` and signs the new list.
Never edit `index.json` by hand: the signature would break.

## 3. Put it on GitHub

1. Make a free account on <https://github.com> and click **New repository**. Name it, for example,
   `my-ple-tweaks`, **Public**, no README.
2. Upload the folder. With git:

   ```sh
   cd ~/my-repo
   echo "ple-repo.json" > .gitignore      # holds a local path, not needed online
   git init -b main && git add . && git commit -m "First tweaks"
   git remote add origin https://github.com/YOURNAME/my-ple-tweaks.git
   git push -u origin main
   ```

   Without git: on the repository page, **Add file → Upload files**, and drag in everything except
   `ple-repo.json`. Keep the folder structure (`packages/`, `icons/`).
3. Your repository address for PLE is:

   ```
   https://raw.githubusercontent.com/YOURNAME/my-ple-tweaks/main/
   ```

4. Check it from your computer:

   ```sh
   ple repo verify https://raw.githubusercontent.com/YOURNAME/my-ple-tweaks/main/ --trust ~/.ple/keys/me.pub
   ```

## 4. Tell users

Put this in your repository's README:

1. Download `me.pub` and open PLE → **Settings → Trusted signing keys → Add key from .pub file…**.
2. PLE → **Browse → Add repository** → paste the address → **Refresh**.

## 5. Release an update

1. Change the code. Raise `version` in `manifest.json`.
2. Pack and add:

   ```sh
   ple pack oldweather --key ~/.ple/keys/me.key
   ple repo add ~/my-repo oldweather/build/ple/com.yourname.oldweather-0.1.1.ple
   ple repo remove ~/my-repo com.yourname.oldweather@0.1.0     # optional: drop the old version
   ```

3. Commit and push. Phones see the update within 12 hours, or at once after **Refresh**.

## Keep your key safe

- Back up `me.key` somewhere offline. If you lose it, you cannot update your tweaks: users must trust a new key.
- If someone else gets it, they can sign tweaks in your name. Make a new key and tell your users.
