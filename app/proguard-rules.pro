# No keep rules needed: the app has no libraries, and Android's build tools keep every
# class named in the manifest. These just make the code smaller.
-repackageclasses ''
-allowaccessmodification
